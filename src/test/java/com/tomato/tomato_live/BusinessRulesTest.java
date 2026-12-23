package com.tomato.tomato_live;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.server.ResponseStatusException;

import com.tomato.tomato_live.dispatch.Dispatch.Handler;
import com.tomato.tomato_live.dto.Api.CreateOrder;
import com.tomato.tomato_live.dto.Api.Line;
import com.tomato.tomato_live.dto.Api.OrderView;
import com.tomato.tomato_live.entity.Domain.DeliveryOffer;
import com.tomato.tomato_live.entity.Domain.MenuItem;
import com.tomato.tomato_live.entity.Domain.OfferStatus;
import com.tomato.tomato_live.entity.Domain.Payment;
import com.tomato.tomato_live.entity.Domain.PaymentStatus;
import com.tomato.tomato_live.entity.Domain.Rider;
import com.tomato.tomato_live.entity.Domain.RiderStatus;
import com.tomato.tomato_live.entity.Order;
import com.tomato.tomato_live.enums.OrderStatus;
import com.tomato.tomato_live.repository.Store.Deliveries;
import com.tomato.tomato_live.repository.Store.Histories;
import com.tomato.tomato_live.repository.Store.Items;
import com.tomato.tomato_live.repository.Store.Menu;
import com.tomato.tomato_live.repository.Store.Offers;
import com.tomato.tomato_live.repository.Store.Orders;
import com.tomato.tomato_live.repository.Store.Payments;
import com.tomato.tomato_live.repository.Store.Restaurants;
import com.tomato.tomato_live.repository.Store.Riders;
import com.tomato.tomato_live.service.Core.ActorsService;
import com.tomato.tomato_live.service.Core.OrdersService;
import com.tomato.tomato_live.service.Lifecycle;
import com.tomato.tomato_live.service.Tracking;

class BusinessRulesTest {
	@Test
	void orderTotalUsesStoredPriceAndRetryIsSafe() {
		Orders orders = mock(Orders.class);
		Restaurants restaurants = mock(Restaurants.class);
		Menu menu = mock(Menu.class);
		Items items = mock(Items.class);
		Payments payments = mock(Payments.class);
		Deliveries deliveries = mock(Deliveries.class);
		Histories histories = mock(Histories.class);
		ActorsService actors = mock(ActorsService.class);
		when(actors.customer(7L)).thenReturn(2L);
		when(restaurants.existsById(3L)).thenReturn(true);
		MenuItem product = new MenuItem();
		product.setId(11L);
		product.setRestaurantId(3L);
		product.setPrice(new BigDecimal("9.50"));
		product.setActive(true);
		when(menu.findById(11L)).thenReturn(Optional.of(product));
		doAnswer(call -> {
			Order o = call.getArgument(0);
			o.setOrderId(55L);
			return o;
		}).when(orders).saveAndFlush(any());
		OrdersService service = new OrdersService(orders, restaurants, menu, items, payments, deliveries, histories,
				actors);
		CreateOrder request = new CreateOrder(3L, List.of(new Line(11L, 2)));
		OrderView first = service.create(7L, "key-1", request);
		assertEquals(new BigDecimal("19.00"), first.totalAmount());
		when(orders.findByCustomerIdAndIdempotencyKey(2L, "key-1")).thenAnswer(c -> {
			Order o = new Order();
			o.setOrderId(55L);
			o.setRestaurantId(3L);
			o.setCustomerId(2L);
			o.setStatus(OrderStatus.PLACED);
			o.setTotalAmount(first.totalAmount());
			o.setRequestHash(service.fingerprint(request));
			return Optional.of(o);
		});
		assertEquals(55L, service.create(7L, "key-1", request).orderId());
		assertThrows(ResponseStatusException.class,
				() -> service.create(7L, "key-1", new CreateOrder(3L, List.of(new Line(11L, 3)))));
		verify(orders, times(1)).saveAndFlush(any());
	}

	@Test
	void invalidTransitionIsRejected() {
		Orders orders = mock(Orders.class);
		ActorsService actors = mock(ActorsService.class);
		Order o = new Order();
		o.setOrderId(1L);
		o.setCustomerId(2L);
		o.setStatus(OrderStatus.PLACED);
		when(orders.lock(1L)).thenReturn(Optional.of(o));
		when(actors.customer(7L)).thenReturn(2L);
		OrdersService views = mock(OrdersService.class);
		doNothing().when(views).authorize(7L, "CUSTOMER", o);
		Lifecycle state = new Lifecycle(orders, mock(Riders.class), mock(Deliveries.class), mock(Histories.class),
				actors, views, mock(Tracking.class));
		assertThrows(ResponseStatusException.class, () -> state.change(7L, "CUSTOMER", 1L, OrderStatus.DELIVERED));
		assertEquals(OrderStatus.PLACED, o.getStatus());
	}

	@Test
	void expiredOfferCannotWinAndCapacityIsChecked() {
		Orders orders = mock(Orders.class);
		Offers offers = mock(Offers.class);
		Riders riders = mock(Riders.class);
		Payments payments = mock(Payments.class);
		Deliveries deliveries = mock(Deliveries.class);
		ActorsService actors = mock(ActorsService.class);
		Handler handler = new Handler(orders, payments, offers, riders, mock(Restaurants.class), deliveries, actors,
				mock(StringRedisTemplate.class), mock(Tracking.class));
		DeliveryOffer offer = new DeliveryOffer();
		offer.setId(12L);
		offer.setOrderId(1L);
		offer.setRiderId(5L);
		offer.setExpiresAt(Instant.now().minusSeconds(1));
		Order order = new Order();
		order.setOrderId(1L);
		order.setStatus(OrderStatus.ACCEPTED);
		when(actors.rider(7L)).thenReturn(5L);
		when(offers.findById(12L)).thenReturn(Optional.of(offer));
		when(orders.lock(1L)).thenReturn(Optional.of(order));
		assertThrows(ResponseStatusException.class, () -> handler.accept(7L, 5L, 12L));
		offer.setExpiresAt(Instant.now().plusSeconds(30));
		Payment payment = new Payment();
		payment.setStatus(PaymentStatus.SUCCESS);
		when(payments.findByOrderId(1L)).thenReturn(Optional.of(payment));
		Rider rider = new Rider();
		rider.setId(5L);
		rider.setLastSeen(Instant.now());
		rider.setStatus(RiderStatus.BUSY);
		rider.setCapacity(1);
		rider.setActiveDeliveries(1);
		when(riders.lock(5L)).thenReturn(Optional.of(rider));
		assertThrows(ResponseStatusException.class, () -> handler.accept(7L, 5L, 12L));
		verify(deliveries, never()).save(any());
	}

	@Test
	void duplicateDeliveryInsertBecomesConflict() {
		Orders orders = mock(Orders.class);
		Offers offers = mock(Offers.class);
		Riders riders = mock(Riders.class);
		Payments payments = mock(Payments.class);
		Deliveries deliveries = mock(Deliveries.class);
		ActorsService actors = mock(ActorsService.class);
		Handler handler = new Handler(orders, payments, offers, riders, mock(Restaurants.class), deliveries, actors,
				mock(StringRedisTemplate.class), mock(Tracking.class));

		DeliveryOffer offer = new DeliveryOffer();
		offer.setId(22L);
		offer.setOrderId(9L);
		offer.setRiderId(5L);
		offer.setExpiresAt(Instant.now().plusSeconds(30));
		Order order = new Order();
		order.setOrderId(9L);
		order.setStatus(OrderStatus.READY);
		Payment payment = new Payment();
		payment.setStatus(PaymentStatus.SUCCESS);
		Rider rider = new Rider();
		rider.setId(5L);
		rider.setStatus(RiderStatus.AVAILABLE);
		rider.setLastSeen(Instant.now());
		rider.setCapacity(2);
		rider.setActiveDeliveries(0);

		when(actors.rider(7L)).thenReturn(5L);
		when(offers.findById(22L)).thenReturn(Optional.of(offer));
		when(orders.lock(9L)).thenReturn(Optional.of(order));
		when(payments.findByOrderId(9L)).thenReturn(Optional.of(payment));
		when(deliveries.findByOrderId(9L)).thenReturn(Optional.empty());
		when(riders.lock(5L)).thenReturn(Optional.of(rider));
		doThrow(new DataIntegrityViolationException("uq_deliveries_order")).when(deliveries).save(any());

		ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> handler.accept(7L, 5L, 22L));
		assertEquals(409, ex.getStatusCode().value());
	}

	@Test
	void acceptingOfferExpiresOtherPendingOffersForOrder() {
		Orders orders = mock(Orders.class);
		Offers offers = mock(Offers.class);
		Riders riders = mock(Riders.class);
		Payments payments = mock(Payments.class);
		Deliveries deliveries = mock(Deliveries.class);
		ActorsService actors = mock(ActorsService.class);
		Handler handler = new Handler(orders, payments, offers, riders, mock(Restaurants.class), deliveries, actors,
				mock(StringRedisTemplate.class), mock(Tracking.class));

		DeliveryOffer winner = new DeliveryOffer();
		winner.setId(31L);
		winner.setOrderId(13L);
		winner.setRiderId(5L);
		winner.setExpiresAt(Instant.now().plusSeconds(30));
		DeliveryOffer sibling = new DeliveryOffer();
		sibling.setId(32L);
		sibling.setOrderId(13L);
		sibling.setRiderId(6L);
		sibling.setStatus(OfferStatus.PENDING);
		sibling.setExpiresAt(Instant.now().plusSeconds(30));
		Order order = new Order();
		order.setOrderId(13L);
		order.setStatus(OrderStatus.ACCEPTED);
		Payment payment = new Payment();
		payment.setStatus(PaymentStatus.SUCCESS);
		Rider rider = new Rider();
		rider.setId(5L);
		rider.setStatus(RiderStatus.AVAILABLE);
		rider.setLastSeen(Instant.now());
		rider.setCapacity(2);
		rider.setActiveDeliveries(0);

		when(actors.rider(7L)).thenReturn(5L);
		when(offers.findById(31L)).thenReturn(Optional.of(winner));
		when(orders.lock(13L)).thenReturn(Optional.of(order));
		when(payments.findByOrderId(13L)).thenReturn(Optional.of(payment));
		when(deliveries.findByOrderId(13L)).thenReturn(Optional.empty());
		when(riders.lock(5L)).thenReturn(Optional.of(rider));
		when(offers.findByOrderIdOrderByCreatedAtAsc(13L)).thenReturn(List.of(winner, sibling));

		assertEquals(13L, handler.accept(7L, 5L, 31L));
		assertEquals(OfferStatus.ACCEPTED, winner.getStatus());
		assertEquals(OfferStatus.EXPIRED, sibling.getStatus());
	}
}