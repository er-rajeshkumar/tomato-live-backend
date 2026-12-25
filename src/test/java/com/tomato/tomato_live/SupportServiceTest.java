package com.tomato.tomato_live;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import com.tomato.tomato_live.dto.Api.Ask;
import com.tomato.tomato_live.dto.Api.DelayCategory;
import com.tomato.tomato_live.dto.Api.EtaView;
import com.tomato.tomato_live.dto.Api.OrderView;
import com.tomato.tomato_live.entity.Domain.Delivery;
import com.tomato.tomato_live.entity.Domain.Payment;
import com.tomato.tomato_live.entity.Domain.PaymentStatus;
import com.tomato.tomato_live.entity.Domain.Rider;
import com.tomato.tomato_live.entity.Domain.RiderLocation;
import com.tomato.tomato_live.entity.Domain.RiderStatus;
import com.tomato.tomato_live.enums.OrderStatus;
import com.tomato.tomato_live.repository.Store.Deliveries;
import com.tomato.tomato_live.repository.Store.Locations;
import com.tomato.tomato_live.repository.Store.Payments;
import com.tomato.tomato_live.repository.Store.Riders;
import com.tomato.tomato_live.service.Core;
import com.tomato.tomato_live.service.Core.OrdersService;
import com.tomato.tomato_live.support.SupportService;
import com.tomato.tomato_live.tracking.EtaEstimator;

class SupportServiceTest {

	@Test
	void validOrderQuestionReturnsGroundedStructuredResponse() {
		Fixture f = fixture(OrderStatus.READY, PaymentStatus.SUCCESS, true, true,
				new EtaView(true, 12, "Estimated minutes until pickup"));
		var answer = f.service.ask(100L, new Ask(55L, "Where is my order?"));

		assertEquals(DelayCategory.RIDER_PICKUP_DELAY, answer.delayCategory());
		assertEquals(OrderStatus.READY, answer.orderStatus());
		assertEquals("SUCCESS", answer.paymentStatus());
		assertTrue(answer.answer().contains("Order 55 is currently READY"));
		assertTrue(answer.answer().contains("Assigned rider ID: 5"));
		assertTrue(answer.answer().contains("ETA: about 12 minute(s)."));
	}

	@Test
	void customerCannotAccessAnotherCustomersOrder() {
		Fixture f = fixture(OrderStatus.ACCEPTED, PaymentStatus.SUCCESS, false, false,
				new EtaView(false, null, "Rider not assigned yet"));
		when(f.orders.get(100L, "CUSTOMER", 55L)).thenThrow(Core.forbidden());

		ResponseStatusException ex = assertThrows(ResponseStatusException.class,
				() -> f.service.ask(100L, new Ask(55L, "status")));
		assertEquals(403, ex.getStatusCode().value());
	}

	@Test
	void classifiesPaymentDelay() {
		Fixture f = fixture(OrderStatus.PLACED, null, false, false,
				new EtaView(false, null, "Payment verification pending"));
		var answer = f.service.ask(100L, new Ask(55L, "late"));
		assertEquals(DelayCategory.PAYMENT_DELAY, answer.delayCategory());
		assertEquals("UNAVAILABLE", answer.paymentStatus());
	}

	@Test
	void classifiesRestaurantPreparationDelay() {
		Fixture f = fixture(OrderStatus.ACCEPTED, PaymentStatus.SUCCESS, false, false,
				new EtaView(false, null, "Restaurant is still preparing the order"));
		var answer = f.service.ask(100L, new Ask(55L, "late"));
		assertEquals(DelayCategory.RESTAURANT_PREPARATION_DELAY, answer.delayCategory());
	}

	@Test
	void classifiesRiderAssignmentDelay() {
		Fixture f = fixture(OrderStatus.READY, PaymentStatus.SUCCESS, false, false,
				new EtaView(false, null, "Rider not assigned yet"));
		var answer = f.service.ask(100L, new Ask(55L, "late"));
		assertEquals(DelayCategory.RIDER_ASSIGNMENT_DELAY, answer.delayCategory());
	}

	@Test
	void classifiesRiderPickupDelay() {
		Fixture f = fixture(OrderStatus.READY, PaymentStatus.SUCCESS, true, false,
				new EtaView(false, null, "Waiting for fresh rider location"));
		var answer = f.service.ask(100L, new Ask(55L, "late"));
		assertEquals(DelayCategory.RIDER_PICKUP_DELAY, answer.delayCategory());
	}

	@Test
	void classifiesDeliveryDelay() {
		Fixture f = fixture(OrderStatus.PICKED_UP, PaymentStatus.SUCCESS, true, true,
				new EtaView(false, null, "ETA unavailable: customer destination is not stored"));
		var answer = f.service.ask(100L, new Ask(55L, "late"));
		assertEquals(DelayCategory.DELIVERY_DELAY, answer.delayCategory());
	}

	@Test
	void classifiesUnknownWhenNoDelayCategoryMatches() {
		Fixture f = fixture(OrderStatus.DELIVERED, PaymentStatus.SUCCESS, true, true,
				new EtaView(false, null, "Order is closed"));
		var answer = f.service.ask(100L, new Ask(55L, "late"));
		assertEquals(DelayCategory.UNKNOWN, answer.delayCategory());
	}

	@Test
	void missingEtaDoesNotInventEstimate() {
		Fixture f = fixture(OrderStatus.READY, PaymentStatus.SUCCESS, true, false,
				new EtaView(false, null, "Waiting for fresh rider location"));
		var answer = f.service.ask(100L, new Ask(55L, "when"));
		assertFalse(answer.eta().available());
		assertNull(answer.eta().minutes());
		assertTrue(answer.answer().contains("ETA unavailable: Waiting for fresh rider location."));
	}

	@Test
	void missingOrderContextIsHandledSafely() {
		Fixture f = fixture(OrderStatus.ACCEPTED, PaymentStatus.SUCCESS, false, false,
				new EtaView(false, null, "Rider not assigned yet"));
		when(f.orders.mine(100L)).thenReturn(List.of());

		ResponseStatusException ex = assertThrows(ResponseStatusException.class,
				() -> f.service.ask(100L, new Ask(null, "Where is my order?")));
		assertEquals(404, ex.getStatusCode().value());
	}

	private Fixture fixture(OrderStatus status, PaymentStatus paymentStatus, boolean withDelivery, boolean withLocation,
			EtaView etaView) {
		OrdersService orders = mock(OrdersService.class);
		Payments payments = mock(Payments.class);
		Deliveries deliveries = mock(Deliveries.class);
		Riders riders = mock(Riders.class);
		Locations locations = mock(Locations.class);
		EtaEstimator eta = mock(EtaEstimator.class);

		OrderView order = new OrderView(55L, status, new BigDecimal("250.00"), 7L, withDelivery ? 5L : null, Instant.now());
		when(orders.get(100L, "CUSTOMER", 55L)).thenReturn(order);
		when(orders.mine(100L)).thenReturn(List.of(order));

		if (paymentStatus == null) {
			when(payments.findByOrderId(55L)).thenReturn(Optional.empty());
		} else {
			Payment payment = new Payment();
			payment.setOrderId(55L);
			payment.setStatus(paymentStatus);
			when(payments.findByOrderId(55L)).thenReturn(Optional.of(payment));
		}

		if (withDelivery) {
			Delivery delivery = new Delivery();
			delivery.setOrderId(55L);
			delivery.setRiderId(5L);
			when(deliveries.findByOrderId(55L)).thenReturn(Optional.of(delivery));
			Rider rider = new Rider();
			rider.setId(5L);
			rider.setStatus(RiderStatus.AVAILABLE);
			when(riders.findById(5L)).thenReturn(Optional.of(rider));
			if (withLocation) {
				RiderLocation location = new RiderLocation();
				location.setRiderId(5L);
				location.setLat(28.6139);
				location.setLng(77.2090);
				location.setUpdatedAt(Instant.now());
				when(locations.findById(5L)).thenReturn(Optional.of(location));
			} else {
				when(locations.findById(5L)).thenReturn(Optional.empty());
			}
		} else {
			when(deliveries.findByOrderId(55L)).thenReturn(Optional.empty());
		}

		when(eta.estimate(55L)).thenReturn(etaView);
		SupportService service = new SupportService(orders, payments, deliveries, riders, locations, eta);
		return new Fixture(service, orders);
	}

	private record Fixture(SupportService service, OrdersService orders) {
	}
}
