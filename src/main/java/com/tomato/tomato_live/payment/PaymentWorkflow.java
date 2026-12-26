package com.tomato.tomato_live.payment;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.regex.Pattern;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.tomato_live.dto.Api.DemoPaymentStatus;
import com.tomato.tomato_live.dto.Api.Webhook;
import com.tomato.tomato_live.dto.Api.WebhookData;
import com.tomato.tomato_live.entity.Domain.Payment;
import com.tomato.tomato_live.entity.Domain.PaymentEvent;
import com.tomato.tomato_live.entity.Domain.PaymentStatus;
import com.tomato.tomato_live.entity.Order;
import com.tomato.tomato_live.enums.OrderStatus;
import com.tomato.tomato_live.repository.Store.Events;
import com.tomato.tomato_live.repository.Store.Orders;
import com.tomato.tomato_live.repository.Store.Payments;
import com.tomato.tomato_live.service.Core;
import com.tomato.tomato_live.service.Lifecycle;

@Service
public class PaymentWorkflow {
	private static final Pattern SIGNATURE = Pattern.compile("^t=([0-9]{1,15}),v1=([0-9a-fA-F]{64})$");
	private final String secret;
	private final ObjectMapper json;
	private final Orders orders;
	private final Payments payments;
	private final Events events;
	private final Lifecycle lifecycle;

	public PaymentWorkflow(@Value("${app.webhook-secret}") String secret, ObjectMapper json, Orders orders,
			Payments payments, Events events, Lifecycle lifecycle) {
		if (secret.isBlank())
			throw new IllegalStateException("WEBHOOK_SECRET required");
		this.secret = secret;
		this.json = json;
		this.orders = orders;
		this.payments = payments;
		this.events = events;
		this.lifecycle = lifecycle;
	}

	public boolean verify(String header, byte[] body) {
		if (header == null)
			return false;
		var m = SIGNATURE.matcher(header);
		if (!m.matches())
			return false;
		try {
			long seconds = Long.parseLong(m.group(1));
			if (Math.abs(Instant.now().getEpochSecond() - seconds) > 300)
				return false;
			byte[] provided = HexFormat.of().parseHex(m.group(2));
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
			mac.update((seconds + ".").getBytes(StandardCharsets.UTF_8));
			return MessageDigest.isEqual(mac.doFinal(body), provided);
		} catch (Exception e) {
			return false;
		}
	}

	@Transactional
	public void receive(String signature, byte[] raw) {
		if (!verify(signature, raw))
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid webhook signature or timestamp");
		Webhook event;
		try {
			event = json.readValue(raw, Webhook.class);
		} catch (Exception e) {
			throw Core.bad("Invalid webhook JSON");
		}
		if (event == null || event.id() == null || event.id().isBlank() || event.id().length() > 128
				|| event.type() == null || event.type().isBlank() || event.data() == null || event.data().orderId() == null
				|| event.data().orderId() < 1 || event.data().amount() == null)
			throw Core.bad("Invalid payment event");
		PaymentStatus eventStatus = switch (event.type()) {
		case "payment.succeeded" -> PaymentStatus.SUCCESS;
		case "payment.failed" -> PaymentStatus.FAILED;
		default -> throw Core.bad("Unsupported payment event type");
		};
		apply(event, eventStatus);
	}

	private void apply(Webhook event, PaymentStatus eventStatus) {
		Order order = orders.lock(event.data().orderId()).orElseThrow(Core::missing);
		if (eventStatus == PaymentStatus.SUCCESS && event.data().amount().compareTo(order.getTotalAmount()) != 0)
			throw Core.conflict("Payment amount mismatch");
		var existing = events.findById(event.id());
		if (existing.isPresent()) {
			if (!existing.get().getOrderId().equals(event.data().orderId())
					|| existing.get().getStatus() != eventStatus)
				throw Core.conflict("Payment event ID reused with different contents");
			return;
		}
		Payment payment = payments.findByOrderId(order.getOrderId()).orElseThrow(Core::missing);
		if (payment.getStatus() == PaymentStatus.PENDING) {
			if (eventStatus == PaymentStatus.SUCCESS) {
				if (order.getStatus() != OrderStatus.PLACED)
					throw Core.conflict("Cancelled or ineligible order");
				payment.setStatus(PaymentStatus.SUCCESS);
				lifecycle.paymentAccepted(order);
			} else
				payment.setStatus(PaymentStatus.FAILED);
		} else if (payment.getStatus() != eventStatus)
			throw Core.conflict("Conflicting payment result");
		PaymentEvent saved = new PaymentEvent();
		saved.setEventId(event.id());
		saved.setOrderId(order.getOrderId());
		saved.setStatus(eventStatus);
		events.save(saved);
	}

	@Transactional
	public void simulateForOrder(Long orderId, DemoPaymentStatus status) {
		Order order = orders.findById(orderId).orElseThrow(Core::missing);
		String type = status == DemoPaymentStatus.SUCCESS ? "payment.succeeded" : "payment.failed";
		Webhook event = new Webhook("evt-demo-" + orderId + "-" + System.currentTimeMillis(), type,
				new WebhookData(orderId, order.getTotalAmount()));
		byte[] raw;
		try {
			raw = json.writeValueAsBytes(event);
		} catch (Exception ex) {
			throw Core.bad("Unable to serialize payment event");
		}
		long ts = Instant.now().getEpochSecond();
		receive("t=" + ts + ",v1=" + sign(ts, raw), raw);
	}

	private String sign(long timestamp, byte[] raw) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
			mac.update((timestamp + ".").getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(mac.doFinal(raw));
		} catch (Exception ex) {
			throw new IllegalStateException("Unable to sign demo webhook", ex);
		}
	}
}