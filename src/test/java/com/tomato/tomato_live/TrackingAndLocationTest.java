package com.tomato.tomato_live;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.geo.Circle;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResult;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.GeoOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.tomato.tomato_live.dispatch.Dispatch.Handler;
import com.tomato.tomato_live.dto.Api.EtaView;
import com.tomato.tomato_live.dto.Api.Location;
import com.tomato.tomato_live.dto.Api.OrderView;
import com.tomato.tomato_live.entity.Domain.Delivery;
import com.tomato.tomato_live.entity.Domain.DeliveryOffer;
import com.tomato.tomato_live.entity.Domain.OfferStatus;
import com.tomato.tomato_live.entity.Domain.Payment;
import com.tomato.tomato_live.entity.Domain.PaymentStatus;
import com.tomato.tomato_live.entity.Domain.Restaurant;
import com.tomato.tomato_live.entity.Domain.Rider;
import com.tomato.tomato_live.entity.Domain.RiderLocation;
import com.tomato.tomato_live.entity.Domain.RiderStatus;
import com.tomato.tomato_live.entity.Order;
import com.tomato.tomato_live.enums.OrderStatus;
import com.tomato.tomato_live.repository.Store.Deliveries;
import com.tomato.tomato_live.repository.Store.Locations;
import com.tomato.tomato_live.repository.Store.Offers;
import com.tomato.tomato_live.repository.Store.Orders;
import com.tomato.tomato_live.repository.Store.Payments;
import com.tomato.tomato_live.repository.Store.Restaurants;
import com.tomato.tomato_live.repository.Store.Riders;
import com.tomato.tomato_live.service.Core;
import com.tomato.tomato_live.service.Core.ActorsService;
import com.tomato.tomato_live.service.Core.OrdersService;
import com.tomato.tomato_live.service.Tracking;
import com.tomato.tomato_live.tracking.EtaEstimator;
import com.tomato.tomato_live.tracking.RiderTracker;

class TrackingAndLocationTest {

	@Test
	void validLocationPingUpdatesRedisAndTimestamp() {
		Riders riders = org.mockito.Mockito.mock(Riders.class);
		Locations locations = org.mockito.Mockito.mock(Locations.class);
		Deliveries deliveries = org.mockito.Mockito.mock(Deliveries.class);
		ActorsService actors = org.mockito.Mockito.mock(ActorsService.class);
		Tracking tracking = org.mockito.Mockito.mock(Tracking.class);
		StringRedisTemplate redis = org.mockito.Mockito.mock(StringRedisTemplate.class);
		@SuppressWarnings("unchecked")
		GeoOperations<String, String> geo = (GeoOperations<String, String>) org.mockito.Mockito.mock(GeoOperations.class);
		when(redis.opsForGeo()).thenReturn(geo);

		Rider rider = new Rider();
		rider.setId(5L);
		rider.setCapacity(2);
		rider.setActiveDeliveries(0);
		when(actors.rider(100L)).thenReturn(5L);
		when(riders.lock(5L)).thenReturn(Optional.of(rider));
		when(locations.findById(5L)).thenReturn(Optional.empty());
		when(deliveries.findByRiderIdAndCompletedAtIsNull(5L)).thenReturn(List.of());

		RiderTracker tracker = new RiderTracker(riders, locations, deliveries, actors, redis, tracking);
		tracker.ping(100L, 5L, new Location(28.6139, 77.2090));

		assertNotNull(rider.getLastSeen());
		assertEquals(RiderStatus.AVAILABLE, rider.getStatus());
		ArgumentCaptor<RiderLocation> saved = ArgumentCaptor.forClass(RiderLocation.class);
		verify(locations).save(saved.capture());
		assertEquals(5L, saved.getValue().getRiderId());
		assertEquals(28.6139, saved.getValue().getLat());
		assertEquals(77.2090, saved.getValue().getLng());
		assertEquals(rider.getLastSeen(), saved.getValue().getUpdatedAt());
		verify(geo).add(RiderTracker.GEO, new Point(77.2090, 28.6139), "5");
	}

	@Test
	void invalidLocationIsRejected() {
		ActorsService actors = org.mockito.Mockito.mock(ActorsService.class);
		when(actors.rider(100L)).thenReturn(5L);
		RiderTracker tracker = new RiderTracker(org.mockito.Mockito.mock(Riders.class), org.mockito.Mockito.mock(Locations.class),
				org.mockito.Mockito.mock(Deliveries.class), actors,
				org.mockito.Mockito.mock(StringRedisTemplate.class), org.mockito.Mockito.mock(Tracking.class));

		ResponseStatusException ex = assertThrows(ResponseStatusException.class,
				() -> tracker.ping(100L, 5L, new Location(91.0, 77.2090)));
		assertEquals(400, ex.getStatusCode().value());
	}

	@Test
	void riderBecomesOfflineAfterSixtySecondsWithoutUpdates() {
		Riders riders = org.mockito.Mockito.mock(Riders.class);
		Locations locations = org.mockito.Mockito.mock(Locations.class);
		Deliveries deliveries = org.mockito.Mockito.mock(Deliveries.class);
		ActorsService actors = org.mockito.Mockito.mock(ActorsService.class);
		Tracking tracking = org.mockito.Mockito.mock(Tracking.class);
		StringRedisTemplate redis = org.mockito.Mockito.mock(StringRedisTemplate.class);
		@SuppressWarnings("unchecked")
		GeoOperations<String, String> geo = (GeoOperations<String, String>) org.mockito.Mockito.mock(GeoOperations.class);
		when(redis.opsForGeo()).thenReturn(geo);

		Rider stale = new Rider();
		stale.setId(5L);
		stale.setStatus(RiderStatus.AVAILABLE);
		stale.setLastSeen(Instant.now().minusSeconds(61));
		when(riders.findByStatusNotAndLastSeenBefore(any(), any())).thenReturn(List.of(stale));
		when(riders.lock(5L)).thenReturn(Optional.of(stale));

		RiderTracker tracker = new RiderTracker(riders, locations, deliveries, actors, redis, tracking);
		tracker.expire();

		assertEquals(RiderStatus.OFFLINE, stale.getStatus());
		verify(geo).remove(RiderTracker.GEO, "5");
	}

	@Test
	void staleRiderIsExcludedFromDispatchEligibility() {
		Orders orders = org.mockito.Mockito.mock(Orders.class);
		Offers offers = org.mockito.Mockito.mock(Offers.class);
		Riders riders = org.mockito.Mockito.mock(Riders.class);
		Payments payments = org.mockito.Mockito.mock(Payments.class);
		Deliveries deliveries = org.mockito.Mockito.mock(Deliveries.class);
		Restaurants restaurants = org.mockito.Mockito.mock(Restaurants.class);
		Tracking tracking = org.mockito.Mockito.mock(Tracking.class);
		StringRedisTemplate redis = org.mockito.Mockito.mock(StringRedisTemplate.class);
		@SuppressWarnings("unchecked")
		GeoOperations<String, String> geo = (GeoOperations<String, String>) org.mockito.Mockito.mock(GeoOperations.class);
		when(redis.opsForGeo()).thenReturn(geo);
		GeoResults<RedisGeoCommands.GeoLocation<String>> found = new GeoResults<>(List.of(
				new GeoResult<>(new RedisGeoCommands.GeoLocation<>("5", new Point(77.2090, 28.6139)), new Distance(0.1))));
		when(geo.radius(anyString(), any(Circle.class), any(RedisGeoCommands.GeoRadiusCommandArgs.class))).thenReturn(found);

		Order ready = new Order();
		ready.setOrderId(50L);
		ready.setRestaurantId(3L);
		ready.setStatus(OrderStatus.READY);
		when(orders.lock(50L)).thenReturn(Optional.of(ready));
		Payment payment = new Payment();
		payment.setStatus(PaymentStatus.SUCCESS);
		when(payments.findByOrderId(50L)).thenReturn(Optional.of(payment));
		when(deliveries.findByOrderId(50L)).thenReturn(Optional.empty());
		when(offers.findFirstByOrderIdAndStatus(50L, OfferStatus.PENDING)).thenReturn(Optional.empty());
		when(offers.findByOrderIdOrderByCreatedAtAsc(50L)).thenReturn(List.of());
		Restaurant restaurant = new Restaurant();
		restaurant.setId(3L);
		restaurant.setLat(28.6139);
		restaurant.setLng(77.2090);
		when(restaurants.findById(3L)).thenReturn(Optional.of(restaurant));
		Rider stale = new Rider();
		stale.setId(5L);
		stale.setStatus(RiderStatus.AVAILABLE);
		stale.setLastSeen(Instant.now().minusSeconds(61));
		stale.setCapacity(2);
		stale.setActiveDeliveries(0);
		when(riders.findById(5L)).thenReturn(Optional.of(stale));

		Handler handler = new Handler(orders, payments, offers, riders, restaurants, deliveries,
				org.mockito.Mockito.mock(ActorsService.class), redis, tracking);
		handler.offerNext(50L);
		verify(offers, never()).save(any());
	}

	@Test
	void authorizedCustomerCanSubscribeToOwnOrder() {
		OrdersService orders = org.mockito.Mockito.mock(OrdersService.class);
		EtaEstimator eta = org.mockito.Mockito.mock(EtaEstimator.class);
		when(orders.get(100L, "CUSTOMER", 99L)).thenReturn(
				new OrderView(99L, OrderStatus.ACCEPTED, new java.math.BigDecimal("10.00"), 1L, null, Instant.now()));
		when(eta.estimate(99L)).thenReturn(new EtaView(false, null, "Rider not assigned yet"));

		Tracking tracking = new Tracking(orders, eta);
		SseEmitter emitter = tracking.subscribe(100L, "CUSTOMER", 99L);

		assertNotNull(emitter);
		verify(orders, times(1)).get(100L, "CUSTOMER", 99L);
	}

	@Test
	void unauthorizedCustomerCannotSubscribeToAnotherOrder() {
		OrdersService orders = org.mockito.Mockito.mock(OrdersService.class);
		EtaEstimator eta = org.mockito.Mockito.mock(EtaEstimator.class);
		when(orders.get(100L, "CUSTOMER", 99L)).thenThrow(Core.forbidden());

		Tracking tracking = new Tracking(orders, eta);
		ResponseStatusException ex = assertThrows(ResponseStatusException.class,
				() -> tracking.subscribe(100L, "CUSTOMER", 99L));
		assertEquals(403, ex.getStatusCode().value());
	}

	@Test
	void locationUpdatePublishesTrackingEventsForActiveDeliveries() {
		Riders riders = org.mockito.Mockito.mock(Riders.class);
		Locations locations = org.mockito.Mockito.mock(Locations.class);
		Deliveries deliveries = org.mockito.Mockito.mock(Deliveries.class);
		ActorsService actors = org.mockito.Mockito.mock(ActorsService.class);
		Tracking tracking = org.mockito.Mockito.mock(Tracking.class);
		StringRedisTemplate redis = org.mockito.Mockito.mock(StringRedisTemplate.class);
		@SuppressWarnings("unchecked")
		GeoOperations<String, String> geo = (GeoOperations<String, String>) org.mockito.Mockito.mock(GeoOperations.class);
		when(redis.opsForGeo()).thenReturn(geo);

		Rider rider = new Rider();
		rider.setId(5L);
		rider.setCapacity(2);
		rider.setActiveDeliveries(1);
		when(actors.rider(100L)).thenReturn(5L);
		when(riders.lock(5L)).thenReturn(Optional.of(rider));
		when(locations.findById(5L)).thenReturn(Optional.of(new RiderLocation()));
		Delivery active = new Delivery();
		active.setOrderId(99L);
		when(deliveries.findByRiderIdAndCompletedAtIsNull(5L)).thenReturn(List.of(active));

		RiderTracker tracker = new RiderTracker(riders, locations, deliveries, actors, redis, tracking);
		Location location = new Location(28.6139, 77.2090);
		tracker.ping(100L, 5L, location);

		verify(tracking).afterCommit(99L, "location", location);
		verify(tracking).publishEtaAfterCommit(99L);
	}

	@Test
	void etaIsUnavailableWhenRequiredInformationIsMissing() {
		Orders orders = org.mockito.Mockito.mock(Orders.class);
		Deliveries deliveries = org.mockito.Mockito.mock(Deliveries.class);
		Locations locations = org.mockito.Mockito.mock(Locations.class);
		Restaurants restaurants = org.mockito.Mockito.mock(Restaurants.class);

		Order order = new Order();
		order.setOrderId(99L);
		order.setStatus(OrderStatus.ACCEPTED);
		when(orders.findById(99L)).thenReturn(Optional.of(order));
		when(deliveries.findByOrderId(99L)).thenReturn(Optional.empty());

		EtaEstimator eta = new EtaEstimator(orders, deliveries, locations, restaurants);
		EtaView view = eta.estimate(99L);
		assertFalse(view.available());
		assertNull(view.minutes());
		assertEquals("Rider not assigned yet", view.reason());
	}
}
