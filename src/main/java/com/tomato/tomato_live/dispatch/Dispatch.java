package com.tomato.tomato_live.dispatch;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.geo.Circle;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.Metrics;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.connection.RedisGeoCommands.GeoRadiusCommandArgs;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.tomato.tomato_live.dto.Api.OfferView;
import com.tomato.tomato_live.entity.Domain.Delivery;
import com.tomato.tomato_live.entity.Domain.DeliveryOffer;
import com.tomato.tomato_live.entity.Domain.OfferStatus;
import com.tomato.tomato_live.entity.Domain.PaymentStatus;
import com.tomato.tomato_live.entity.Domain.Restaurant;
import com.tomato.tomato_live.entity.Domain.Rider;
import com.tomato.tomato_live.entity.Domain.RiderStatus;
import com.tomato.tomato_live.entity.Order;
import com.tomato.tomato_live.enums.OrderStatus;
import com.tomato.tomato_live.repository.Store.Deliveries;
import com.tomato.tomato_live.repository.Store.Offers;
import com.tomato.tomato_live.repository.Store.Orders;
import com.tomato.tomato_live.repository.Store.Payments;
import com.tomato.tomato_live.repository.Store.Restaurants;
import com.tomato.tomato_live.repository.Store.Riders;
import com.tomato.tomato_live.service.Core;
import com.tomato.tomato_live.service.Core.ActorsService;
import com.tomato.tomato_live.service.Tracking;
import com.tomato.tomato_live.tracking.RiderTracker;

public final class Dispatch {
	private Dispatch() {
	}

	@Service
	public static class Worker {
		private final Orders orders;
		private final Handler handler;

		public Worker(Orders orders, Handler handler) {
			this.orders = orders;
			this.handler = handler;
		}

		@Scheduled(fixedDelay = 2000)
		public void poll() {
			// Advance orders immediately when their outstanding offers time out.
			for (Long orderId : handler.expirePendingOffers()) {
				try {
					handler.offerNext(orderId);
				} catch (Exception ex) {
					org.slf4j.LoggerFactory.getLogger(Worker.class)
							.warn("Dispatch retry scheduled for expired-offer order {}", orderId);
				}
			}
			// A committed payment makes the order visible; worker failures leave it
			// eligible for the next poll.
			var batch = orders.dispatchable(List.of(OrderStatus.ACCEPTED, OrderStatus.READY), PageRequest.of(0, 100));
			for (Order order : batch) {
				try {
					handler.offerNext(order.getOrderId());
				} catch (Exception ex) {
					org.slf4j.LoggerFactory.getLogger(Worker.class).warn("Dispatch retry scheduled for order {}",
							order.getOrderId());
				}
			}
		}
	}

	@Service
	public static class Handler {
		private final Orders orders;
		private final Payments payments;
		private final Offers offers;
		private final Riders riders;
		private final Restaurants restaurants;
		private final Deliveries deliveries;
		private final ActorsService actors;
		private final StringRedisTemplate redis;
		private final Tracking tracking;

		public Handler(Orders orders, Payments payments, Offers offers, Riders riders, Restaurants restaurants,
				Deliveries deliveries, ActorsService actors, StringRedisTemplate redis, Tracking tracking) {
			this.orders = orders;
			this.payments = payments;
			this.offers = offers;
			this.riders = riders;
			this.restaurants = restaurants;
			this.deliveries = deliveries;
			this.actors = actors;
			this.redis = redis;
			this.tracking = tracking;
		}

		@Transactional
		public Set<Long> expirePendingOffers() {
			Instant now = Instant.now();
			Set<Long> orderIds = new HashSet<>();
			for (DeliveryOffer offer : offers.findByStatusAndExpiresAtBefore(OfferStatus.PENDING, now)) {
				offer.setStatus(OfferStatus.EXPIRED);
				orderIds.add(offer.getOrderId());
			}
			return orderIds;
		}

		@Transactional
		public void offerNext(Long orderId) {
			Order order = orders.lock(orderId).orElseThrow(Core::missing);
			if (order.getStatus() != OrderStatus.ACCEPTED && order.getStatus() != OrderStatus.READY)
				return;
			if (payments.findByOrderId(orderId).map(p -> p.getStatus() != PaymentStatus.SUCCESS).orElse(true))
				return;
			if (deliveries.findByOrderId(orderId).map(d -> d.getRiderId() != null).orElse(false))
				return;
			var pending = offers.findFirstByOrderIdAndStatus(orderId, OfferStatus.PENDING);
			if (pending.isPresent()) {
				if (pending.get().getExpiresAt().isAfter(Instant.now()))
					return;
				pending.get().setStatus(OfferStatus.EXPIRED);
			}
			Set<Long> attempted = offers.findByOrderIdOrderByCreatedAtAsc(orderId).stream()
					.map(DeliveryOffer::getRiderId).collect(Collectors.toSet());
			Restaurant restaurant = restaurants.findById(order.getRestaurantId()).orElseThrow(Core::missing);
			var found = redis.opsForGeo().radius(RiderTracker.GEO,
					new Circle(new Point(restaurant.getLng(), restaurant.getLat()),
							new Distance(20, Metrics.KILOMETERS)),
					GeoRadiusCommandArgs.newGeoRadiusArgs().sortAscending().includeDistance().limit(500));
			if (found == null)
				return;
			for (var candidate : found) {
				Long riderId = Long.valueOf(candidate.getContent().getName());
				if (attempted.contains(riderId))
					continue;
				Rider rider = riders.findById(riderId).orElse(null);
				if (rider == null || rider.getStatus() != RiderStatus.AVAILABLE || rider.getLastSeen() == null
						|| rider.getLastSeen().isBefore(Instant.now().minusSeconds(60))
						|| rider.getActiveDeliveries() >= rider.getCapacity())
					continue;
				DeliveryOffer offer = new DeliveryOffer();
				offer.setOrderId(orderId);
				offer.setRiderId(riderId);
				offer.setExpiresAt(Instant.now().plusSeconds(30));
				offers.save(offer);
				tracking.afterCommit(orderId, "offer", new OfferView(offer.getId(), orderId, offer.getExpiresAt()));
				return;
			}
		}

		@Transactional(readOnly = true)
		public List<OfferView> list(Long user, Long riderId) {
			if (!actors.rider(user).equals(riderId))
				throw Core.forbidden();
			return offers.findByRiderIdAndStatusAndExpiresAtAfter(riderId, OfferStatus.PENDING, Instant.now()).stream()
					.map(o -> new OfferView(o.getId(), o.getOrderId(), o.getExpiresAt())).toList();
		}

		// Earlier rider/offer reads must not freeze a REPEATABLE_READ snapshot before
		// the order lock.
		@Transactional(isolation = Isolation.READ_COMMITTED)
		public Long accept(Long user, Long riderId, Long offerId) {
			if (!actors.rider(user).equals(riderId))
				throw Core.forbidden();
			DeliveryOffer existing = offers.findById(offerId).orElseThrow(Core::missing);
			if (!existing.getRiderId().equals(riderId))
				throw Core.forbidden();
			Order order = orders.lock(existing.getOrderId()).orElseThrow(Core::missing);
			DeliveryOffer offer = offers.findById(offerId).orElseThrow(Core::missing);
			if (offer.getStatus() != OfferStatus.PENDING || !offer.getExpiresAt().isAfter(Instant.now()))
				throw Core.conflict("Offer expired or unavailable");
			if (order.getStatus() != OrderStatus.ACCEPTED && order.getStatus() != OrderStatus.READY)
				throw Core.conflict("Order not dispatchable");
			if (payments.findByOrderId(order.getOrderId()).map(p -> p.getStatus() != PaymentStatus.SUCCESS)
					.orElse(true))
				throw Core.conflict("Payment not verified");
			if (deliveries.findByOrderId(order.getOrderId()).isPresent())
				throw Core.conflict("Already assigned");
			Rider rider = riders.lock(riderId).orElseThrow(Core::missing);
			if (rider.getStatus() == RiderStatus.OFFLINE || rider.getLastSeen() == null
					|| rider.getLastSeen().isBefore(Instant.now().minusSeconds(60))
					|| rider.getActiveDeliveries() >= rider.getCapacity())
				throw Core.conflict("Rider unavailable or full");
			rider.setActiveDeliveries(rider.getActiveDeliveries() + 1);
			if (rider.getActiveDeliveries() >= rider.getCapacity())
				rider.setStatus(RiderStatus.BUSY);
			Delivery delivery = new Delivery();
			delivery.setOrderId(order.getOrderId());
			delivery.setRiderId(riderId);
			delivery.setAssignedAt(Instant.now());
			try {
				deliveries.save(delivery);
			} catch (DataIntegrityViolationException ex) {
				throw Core.conflict("Already assigned");
			}
			offer.setStatus(OfferStatus.ACCEPTED);
			for (DeliveryOffer sibling : offers.findByOrderIdOrderByCreatedAtAsc(order.getOrderId())) {
				if (!sibling.getId().equals(offer.getId()) && sibling.getStatus() == OfferStatus.PENDING)
					sibling.setStatus(OfferStatus.EXPIRED);
			}
			tracking.afterCommit(order.getOrderId(), "assignment", riderId);
			tracking.publishEtaAfterCommit(order.getOrderId());
			return delivery.getOrderId();
		}
	}
}