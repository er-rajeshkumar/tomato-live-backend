package com.tomato.tomato_live;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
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
	void verifiesExactBytesAndRejectsTampering() throws Exception {
		byte[] raw = "{\"event_id\":\"evt-1\"}".getBytes(StandardCharsets.UTF_8);
		String header = sign(Instant.now().getEpochSecond(), raw);
		assertTrue(verifier.verify(header, raw));
		assertFalse(verifier.verify(header, " {\"event_id\":\"evt-1\"}".getBytes(StandardCharsets.UTF_8)));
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
		byte[] body = "{\"event_id\":\"evt-101\",\"order_id\":101,\"status\":\"SUCCESS\"}"
				.getBytes(StandardCharsets.UTF_8);
		String header = sign(timestamp, body);

		workflow.receive(header, body);
		workflow.receive(header, body);

		verify(lifecycle, times(1)).paymentAccepted(order);
		verify(events, times(1)).save(any(PaymentEvent.class));
	}
}