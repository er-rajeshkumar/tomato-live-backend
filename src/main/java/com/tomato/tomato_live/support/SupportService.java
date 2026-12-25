package com.tomato.tomato_live.support;

import java.time.Instant;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.tomato.tomato_live.dto.Api.Answer;
import com.tomato.tomato_live.dto.Api.Ask;
import com.tomato.tomato_live.dto.Api.DelayCategory;
import com.tomato.tomato_live.dto.Api.EtaView;
import com.tomato.tomato_live.dto.Api.OrderView;
import com.tomato.tomato_live.entity.Domain.Delivery;
import com.tomato.tomato_live.entity.Domain.Payment;
import com.tomato.tomato_live.entity.Domain.PaymentStatus;
import com.tomato.tomato_live.entity.Domain.Rider;
import com.tomato.tomato_live.entity.Domain.RiderLocation;
import com.tomato.tomato_live.enums.OrderStatus;
import com.tomato.tomato_live.repository.Store.Deliveries;
import com.tomato.tomato_live.repository.Store.Locations;
import com.tomato.tomato_live.repository.Store.Payments;
import com.tomato.tomato_live.repository.Store.Riders;
import com.tomato.tomato_live.service.Core;
import com.tomato.tomato_live.service.Core.OrdersService;
import com.tomato.tomato_live.tracking.EtaEstimator;

@Service
public class SupportService {
	private final OrdersService orders;
	private final Payments payments;
	private final Deliveries deliveries;
	private final Riders riders;
	private final Locations locations;
	private final EtaEstimator eta;

	public SupportService(OrdersService orders, Payments payments, Deliveries deliveries, Riders riders,
			Locations locations, EtaEstimator eta) {
		this.orders = orders;
		this.payments = payments;
		this.deliveries = deliveries;
		this.riders = riders;
		this.locations = locations;
		this.eta = eta;
	}

	@Transactional(readOnly = true)
	@PreAuthorize("hasRole('CUSTOMER')")
	public Answer ask(Long user, Ask request) {
		Long orderId = request.orderId() != null ? request.orderId()
				: orders.mine(user).stream().findFirst().orElseThrow(Core::missing).orderId();
		OrderView order = orders.get(user, "CUSTOMER", orderId);
		Payment payment = payments.findByOrderId(order.orderId()).orElse(null);
		Delivery delivery = deliveries.findByOrderId(order.orderId()).orElse(null);
		Rider rider = delivery == null || delivery.getRiderId() == null ? null
				: riders.findById(delivery.getRiderId()).orElse(null);
		RiderLocation location = delivery == null || delivery.getRiderId() == null ? null
				: locations.findById(delivery.getRiderId()).orElse(null);
		EtaView etaView = eta.estimate(order.orderId());

		DelayCategory category = classify(order.status(), payment, delivery);
		String paymentStatus = payment == null ? "UNAVAILABLE" : payment.getStatus().name();
		String answer = groundedAnswer(order, paymentStatus, category, delivery, rider, location, etaView);
		return new Answer(answer, category, order.status(), paymentStatus, etaView, order);
	}

	private DelayCategory classify(OrderStatus status, Payment payment, Delivery delivery) {
		if (payment == null || payment.getStatus() != PaymentStatus.SUCCESS)
			return DelayCategory.PAYMENT_DELAY;
		if (status == OrderStatus.ACCEPTED)
			return DelayCategory.RESTAURANT_PREPARATION_DELAY;
		if (status == OrderStatus.READY && (delivery == null || delivery.getRiderId() == null))
			return DelayCategory.RIDER_ASSIGNMENT_DELAY;
		if (status == OrderStatus.READY)
			return DelayCategory.RIDER_PICKUP_DELAY;
		if (status == OrderStatus.PICKED_UP)
			return DelayCategory.DELIVERY_DELAY;
		return DelayCategory.UNKNOWN;
	}

	private String groundedAnswer(OrderView order, String paymentStatus, DelayCategory category, Delivery delivery, Rider rider,
			RiderLocation location, com.tomato.tomato_live.dto.Api.EtaView etaView) {
		StringBuilder text = new StringBuilder();
		text.append("Order ").append(order.orderId()).append(" is currently ").append(order.status()).append(". ");
		text.append("Payment status: ").append(paymentStatus).append(". ");
		text.append("Delay category: ").append(category).append(". ");

		if (delivery == null || delivery.getRiderId() == null) {
			text.append("No rider assignment is confirmed yet. ");
		} else {
			text.append("Assigned rider ID: ").append(delivery.getRiderId()).append(". ");
			text.append("Rider status: ").append(rider == null ? "UNAVAILABLE" : rider.getStatus()).append(". ");
			if (location == null) {
				text.append("Latest rider location is unavailable. ");
			} else {
				text.append("Latest rider location: ").append(location.getLat()).append(", ").append(location.getLng())
						.append(" at ").append(location.getUpdatedAt()).append(". ");
			}
		}

		if (etaView.available() && etaView.minutes() != null) {
			text.append("ETA: about ").append(etaView.minutes()).append(" minute(s). ");
		} else {
			text.append("ETA unavailable: ").append(etaView.reason()).append(".");
		}
		return text.toString();
	}
}