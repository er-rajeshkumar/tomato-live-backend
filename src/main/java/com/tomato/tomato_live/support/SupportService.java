package com.tomato.tomato_live.support;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.tomato.tomato_live.dto.Api.Answer;
import com.tomato.tomato_live.dto.Api.Ask;
import com.tomato.tomato_live.dto.Api.OrderView;
import com.tomato.tomato_live.entity.Domain.Delivery;
import com.tomato.tomato_live.entity.Domain.Payment;
import com.tomato.tomato_live.entity.Domain.PaymentStatus;
import com.tomato.tomato_live.repository.Store.Deliveries;
import com.tomato.tomato_live.repository.Store.Payments;
import com.tomato.tomato_live.service.Core;
import com.tomato.tomato_live.service.Core.OrdersService;

@Service
public class SupportService {
	private final OrdersService orders;
	private final Payments payments;
	private final Deliveries deliveries;

	public SupportService(OrdersService orders, Payments payments, Deliveries deliveries) {
		this.orders = orders;
		this.payments = payments;
		this.deliveries = deliveries;
	}

	@Transactional(readOnly = true)
	@PreAuthorize("hasRole('CUSTOMER')")
	public Answer ask(Long user, Ask request) {
		Long orderId = request.orderId() != null ? request.orderId()
				: orders.mine(user).stream().findFirst().orElseThrow(Core::missing).orderId();
		OrderView order = orders.get(user, "CUSTOMER", orderId);
		Payment payment = payments.findByOrderId(order.orderId()).orElse(null);
		Delivery delivery = deliveries.findByOrderId(order.orderId()).orElse(null);
		String question = request.question().toLowerCase(Locale.ROOT);
		String answer = "Order " + order.orderId() + " is " + order.status() + ".";
		if (question.contains("late") || question.contains("delay") || question.contains("why")) {
			if (payment == null || payment.getStatus() != PaymentStatus.SUCCESS)
				answer += " Payment has not been verified successfully.";
			else if (delivery == null || delivery.getRiderId() == null)
				answer += " No rider has accepted a delivery offer yet.";
			else if (order.status() == com.tomato.tomato_live.enums.OrderStatus.ACCEPTED)
				answer += " Restaurant preparation is not yet marked ready.";
			else if (order.status() == com.tomato.tomato_live.enums.OrderStatus.READY)
				answer += " Pickup has not been recorded yet.";
			else
				answer += " The system has no confirmed reason for a delay.";
			if (Duration.between(order.createdAt(), Instant.now()).toMinutes() > 45)
				answer += " It has been over 45 minutes since placement.";
		}
		if (question.contains("eta") || question.contains("when") || question.contains("estimated"))
			answer += " A reliable ETA is unavailable because route/travel-time estimates are not configured.";
		if (question.contains("rider") || question.contains("pickup"))
			answer += delivery == null || delivery.getRiderId() == null ? " A rider has not been assigned."
					: " Assigned rider ID: " + delivery.getRiderId() + ".";
		return new Answer(answer, order);
	}
}