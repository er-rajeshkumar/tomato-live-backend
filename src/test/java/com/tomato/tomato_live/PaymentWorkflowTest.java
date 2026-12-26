package com.tomato.tomato_live;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.tomato_live.dto.Api.Webhook;
import com.tomato.tomato_live.entity.Domain.Payment;
import com.tomato.tomato_live.entity.Domain.PaymentEvent;
import com.tomato.tomato_live.entity.Domain.PaymentStatus;
import com.tomato.tomato_live.entity.Order;
import com.tomato.tomato_live.payment.PaymentWorkflow;
import com.tomato.tomato_live.repository.Store.Events;
import com.tomato.tomato_live.repository.Store.Orders;
import com.tomato.tomato_live.repository.Store.Payments;
import com.tomato.tomato_live.service.Lifecycle;

class PaymentWorkflowTest {
	private static final String SECRET = "whsec_aiopen_r2_test"; // Published development-only test secret
	private final PaymentWorkflow verifier = new PaymentWorkflow(SECRET, new ObjectMapper(), mock(Orders.class),
			mock(Payments.class), mock(Events.class), mock(Lifecycle.class));

	private String sign(long timestamp, byte[] body) throws Exception {
		Mac mac = Mac.getInstance("HmacSHA256");
		mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
		mac.update((timestamp + ".").getBytes(StandardCharsets.UTF_8));
		return "t=" + timestamp + ",v1=" + HexFormat.of().formatHex(mac.doFinal(body));
	}

	@Test
	void nestedWebhookJsonDeserializesAllRequiredFields() throws Exception {
		ObjectMapper json = new ObjectMapper();
		Webhook event = json.readValue(
				"{" + "\"id\":\"evt-1\"," + "\"type\":\"payment.succeeded\","
						+ "\"data\":{\"order_id\":101,\"amount\":250.00}" + "}",
				Webhook.class);
		assertEquals("evt-1", event.id());
		assertEquals("payment.succeeded", event.type());
		assertEquals(101L, event.data().orderId());
		assertEquals(0, event.data().amount().compareTo(new java.math.BigDecimal("250.00")));
	}

	@Test
	void verifiesExactBytesAndRejectsTampering() throws Exception {
		byte[] raw = "{\"id\":\"evt-1\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":1,\"amount\":10.00}}"
				.getBytes(StandardCharsets.UTF_8);
		String header = sign(Instant.now().getEpochSecond(), raw);
		assertTrue(verifier.verify(header, raw));
		assertFalse(verifier.verify(header,
				" {\"id\":\"evt-1\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":1,\"amount\":10.00}}"
						.getBytes(StandardCharsets.UTF_8)));
		assertFalse(verifier.verify("t=0,v1=" + "0".repeat(64), raw));
		assertFalse(verifier.verify(null, raw));
	}

	@Test
	void rejectsOldAndFutureTimestamps() throws Exception {
		byte[] raw = "{}".getBytes(StandardCharsets.UTF_8);
		assertFalse(verifier.verify(sign(Instant.now().minusSeconds(301).getEpochSecond(), raw), raw));
		assertFalse(verifier.verify(sign(Instant.now().plusSeconds(301).getEpochSecond(), raw), raw));
	}

	@Test
	void duplicateWebhookEventIsIdempotent() throws Exception {
		Orders orders = mock(Orders.class);
		Payments payments = mock(Payments.class);
		Events events = mock(Events.class);
		Lifecycle lifecycle = mock(Lifecycle.class);
		PaymentWorkflow workflow = new PaymentWorkflow(SECRET, new ObjectMapper(), orders, payments, events, lifecycle);

		Order order = new Order();
		order.setOrderId(101L);
		order.setTotalAmount(new BigDecimal("25.00"));
		order.setStatus(com.tomato.tomato_live.enums.OrderStatus.PLACED);
		Payment payment = new Payment();
		payment.setOrderId(101L);
		payment.setStatus(PaymentStatus.PENDING);
		PaymentEvent seen = new PaymentEvent();
		seen.setEventId("evt-101");
		seen.setOrderId(101L);
		seen.setStatus(PaymentStatus.SUCCESS);

		when(orders.lock(101L)).thenReturn(Optional.of(order));
		when(payments.findByOrderId(101L)).thenReturn(Optional.of(payment));
		when(events.findById("evt-101")).thenReturn(Optional.empty(), Optional.of(seen));

		long timestamp = Instant.now().getEpochSecond();
		byte[] body = "{\"id\":\"evt-101\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":101,\"amount\":25.00}}"
				.getBytes(StandardCharsets.UTF_8);
		String header = sign(timestamp, body);

		workflow.receive(header, body);
		workflow.receive(header, body);

		verify(lifecycle, times(1)).paymentAccepted(order);
		verify(events, times(1)).save(any(PaymentEvent.class));
	}

	@Test
	void matchingAmountMarksPaymentSuccessAndAcceptsOrder() throws Exception {
		Orders orders = mock(Orders.class);
		Payments payments = mock(Payments.class);
		Events events = mock(Events.class);
		Lifecycle lifecycle = mock(Lifecycle.class);
		PaymentWorkflow workflow = new PaymentWorkflow(SECRET, new ObjectMapper(), orders, payments, events, lifecycle);

		Order order = new Order();
		order.setOrderId(201L);
		order.setTotalAmount(new BigDecimal("250.00"));
		order.setStatus(com.tomato.tomato_live.enums.OrderStatus.PLACED);
		Payment payment = new Payment();
		payment.setOrderId(201L);
		payment.setStatus(PaymentStatus.PENDING);

		when(orders.lock(201L)).thenReturn(Optional.of(order));
		when(payments.findByOrderId(201L)).thenReturn(Optional.of(payment));
		when(events.findById("evt-201")).thenReturn(Optional.empty());

		byte[] body = "{\"id\":\"evt-201\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":201,\"amount\":250.00}}"
				.getBytes(StandardCharsets.UTF_8);
		String header = sign(Instant.now().getEpochSecond(), body);

		workflow.receive(header, body);

		assertEquals(PaymentStatus.SUCCESS, payment.getStatus());
		verify(lifecycle).paymentAccepted(order);
		verify(events).save(any(PaymentEvent.class));
	}

	@Test
	void mismatchedAmountIsRejectedWithoutStateChanges() throws Exception {
		Orders orders = mock(Orders.class);
		Payments payments = mock(Payments.class);
		Events events = mock(Events.class);
		Lifecycle lifecycle = mock(Lifecycle.class);
		PaymentWorkflow workflow = new PaymentWorkflow(SECRET, new ObjectMapper(), orders, payments, events, lifecycle);

		Order order = new Order();
		order.setOrderId(202L);
		order.setTotalAmount(new BigDecimal("250.00"));
		order.setStatus(com.tomato.tomato_live.enums.OrderStatus.PLACED);
		Payment payment = new Payment();
		payment.setOrderId(202L);
		payment.setStatus(PaymentStatus.PENDING);

		when(orders.lock(202L)).thenReturn(Optional.of(order));
		when(payments.findByOrderId(202L)).thenReturn(Optional.of(payment));

		byte[] body = "{\"id\":\"evt-202\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":202,\"amount\":251.00}}"
				.getBytes(StandardCharsets.UTF_8);
		String header = sign(Instant.now().getEpochSecond(), body);

		ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> workflow.receive(header, body));
		assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
		assertEquals(PaymentStatus.PENDING, payment.getStatus());
		verify(lifecycle, never()).paymentAccepted(order);
		verify(events, never()).save(any(PaymentEvent.class));
	}

	@Test
	void amountScaleDifferencesAreTreatedAsEqual() throws Exception {
		Orders orders = mock(Orders.class);
		Payments payments = mock(Payments.class);
		Events events = mock(Events.class);
		Lifecycle lifecycle = mock(Lifecycle.class);
		PaymentWorkflow workflow = new PaymentWorkflow(SECRET, new ObjectMapper(), orders, payments, events, lifecycle);

		Order order = new Order();
		order.setOrderId(203L);
		order.setTotalAmount(new BigDecimal("250.00"));
		order.setStatus(com.tomato.tomato_live.enums.OrderStatus.PLACED);
		Payment payment = new Payment();
		payment.setOrderId(203L);
		payment.setStatus(PaymentStatus.PENDING);

		when(orders.lock(203L)).thenReturn(Optional.of(order));
		when(payments.findByOrderId(203L)).thenReturn(Optional.of(payment));
		when(events.findById("evt-203")).thenReturn(Optional.empty());

		byte[] body = "{\"id\":\"evt-203\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":203,\"amount\":250.0}}"
				.getBytes(StandardCharsets.UTF_8);
		String header = sign(Instant.now().getEpochSecond(), body);

		workflow.receive(header, body);

		assertEquals(PaymentStatus.SUCCESS, payment.getStatus());
		verify(lifecycle).paymentAccepted(order);
	}

	@Test
	void receiveRejectsInvalidSignature() {
		ResponseStatusException ex = assertThrows(ResponseStatusException.class,
				() -> verifier.receive("t=1,v1=" + "0".repeat(64),
						"{\"id\":\"evt\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":1,\"amount\":1.00}}"
								.getBytes(StandardCharsets.UTF_8)));
		assertEquals(HttpStatus.UNAUTHORIZED, ex.getStatusCode());
	}

	@Test
	void demoSimulationRejectsIneligibleOrderState() {
		Orders orders = mock(Orders.class);
		Payments payments = mock(Payments.class);
		Events events = mock(Events.class);
		Lifecycle lifecycle = mock(Lifecycle.class);
		PaymentWorkflow workflow = new PaymentWorkflow(SECRET, new ObjectMapper(), orders, payments, events, lifecycle);

		Order order = new Order();
		order.setOrderId(301L);
		order.setTotalAmount(new BigDecimal("40.00"));
		order.setStatus(com.tomato.tomato_live.enums.OrderStatus.CANCELLED);
		Payment payment = new Payment();
		payment.setOrderId(301L);
		payment.setStatus(PaymentStatus.PENDING);

		when(orders.findById(301L)).thenReturn(Optional.of(order));
		when(orders.lock(301L)).thenReturn(Optional.of(order));
		when(payments.findByOrderId(301L)).thenReturn(Optional.of(payment));
		when(events.findById(any())).thenReturn(Optional.empty());

		ResponseStatusException ex = assertThrows(ResponseStatusException.class,
				() -> workflow.simulateForOrder(301L, com.tomato.tomato_live.dto.Api.DemoPaymentStatus.SUCCESS));
		assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
		assertEquals(PaymentStatus.PENDING, payment.getStatus());
		verify(lifecycle, never()).paymentAccepted(order);
	}

	@Test
	void demoSimulationSuccessUpdatesPaymentAndLifecycle() {
		Orders orders = mock(Orders.class);
		Payments payments = mock(Payments.class);
		Events events = mock(Events.class);
		Lifecycle lifecycle = mock(Lifecycle.class);
		PaymentWorkflow workflow = new PaymentWorkflow(SECRET, new ObjectMapper(), orders, payments, events, lifecycle);

		Order order = new Order();
		order.setOrderId(302L);
		order.setTotalAmount(new BigDecimal("55.00"));
		order.setStatus(com.tomato.tomato_live.enums.OrderStatus.PLACED);
		Payment payment = new Payment();
		payment.setOrderId(302L);
		payment.setStatus(PaymentStatus.PENDING);

		when(orders.findById(302L)).thenReturn(Optional.of(order));
		when(orders.lock(302L)).thenReturn(Optional.of(order));
		when(payments.findByOrderId(302L)).thenReturn(Optional.of(payment));
		when(events.findById(any())).thenReturn(Optional.empty());

		workflow.simulateForOrder(302L, com.tomato.tomato_live.dto.Api.DemoPaymentStatus.SUCCESS);

		assertEquals(PaymentStatus.SUCCESS, payment.getStatus());
		verify(lifecycle).paymentAccepted(order);
		verify(events).save(any(PaymentEvent.class));
	}

	@Test
	void receiveRejectsUnsupportedType() throws Exception {
		long timestamp = Instant.now().getEpochSecond();
		byte[] body = "{\"id\":\"evt-unsupported\",\"type\":\"payment.unknown\",\"data\":{\"order_id\":101,\"amount\":25.00}}"
				.getBytes(StandardCharsets.UTF_8);
		String header = sign(timestamp, body);
		ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> verifier.receive(header, body));
		assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
	}

	@Test
	void receiveRejectsExpiredTimestamp() throws Exception {
		byte[] body = "{\"id\":\"evt-expired\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":1,\"amount\":10.00}}"
				.getBytes(StandardCharsets.UTF_8);
		String header = sign(Instant.now().minusSeconds(301).getEpochSecond(), body);
		ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> verifier.receive(header, body));
		assertEquals(HttpStatus.UNAUTHORIZED, ex.getStatusCode());
	}

	@Test
	void failedEventDoesNotAcceptOrder() throws Exception {
		Orders orders = mock(Orders.class);
		Payments payments = mock(Payments.class);
		Events events = mock(Events.class);
		Lifecycle lifecycle = mock(Lifecycle.class);
		PaymentWorkflow workflow = new PaymentWorkflow(SECRET, new ObjectMapper(), orders, payments, events, lifecycle);

		Order order = new Order();
		order.setOrderId(102L);
		order.setStatus(com.tomato.tomato_live.enums.OrderStatus.PLACED);
		Payment payment = new Payment();
		payment.setOrderId(102L);
		payment.setStatus(PaymentStatus.PENDING);

		when(orders.lock(102L)).thenReturn(Optional.of(order));
		when(payments.findByOrderId(102L)).thenReturn(Optional.of(payment));
		when(events.findById("evt-102")).thenReturn(Optional.empty());

		byte[] body = "{\"id\":\"evt-102\",\"type\":\"payment.failed\",\"data\":{\"order_id\":102,\"amount\":20.00}}"
				.getBytes(StandardCharsets.UTF_8);
		String header = sign(Instant.now().getEpochSecond(), body);
		workflow.receive(header, body);

		assertEquals(PaymentStatus.FAILED, payment.getStatus());
		verify(lifecycle, never()).paymentAccepted(order);
	}
}