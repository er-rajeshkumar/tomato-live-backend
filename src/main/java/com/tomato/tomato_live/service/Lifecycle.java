package com.tomato.tomato_live.service;

import java.time.Instant;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.tomato.tomato_live.dto.Api.OrderView;
import com.tomato.tomato_live.entity.Domain.Delivery;
import com.tomato.tomato_live.entity.Domain.History;
import com.tomato.tomato_live.entity.Domain.Rider;
import com.tomato.tomato_live.entity.Domain.RiderStatus;
import com.tomato.tomato_live.entity.Order;
import com.tomato.tomato_live.enums.OrderStatus;
import com.tomato.tomato_live.repository.Store.Deliveries;
import com.tomato.tomato_live.repository.Store.Histories;
import com.tomato.tomato_live.repository.Store.Orders;
import com.tomato.tomato_live.repository.Store.Riders;
import com.tomato.tomato_live.service.Core.ActorsService;
import com.tomato.tomato_live.service.Core.OrdersService;

@Service
public class Lifecycle {
	private final Orders orders;
	private final Riders riders;
	private final Deliveries deliveries;
	private final Histories histories;
	private final ActorsService actors;
	private final OrdersService orderService;
	private final Tracking tracking;

	public Lifecycle(Orders orders, Riders riders, Deliveries deliveries, Histories histories, ActorsService actors,
			OrdersService orderService, Tracking tracking) {
		this.orders = orders;
		this.riders = riders;
		this.deliveries = deliveries;
		this.histories = histories;
		this.actors = actors;
		this.orderService = orderService;
		this.tracking = tracking;
	}

	@Transactional
	public OrderView change(Long user, String role, Long id, OrderStatus next) {
		Order o = orders.lock(id).orElseThrow(Core::missing);
		orderService.authorize(user, role, o);
		OrderStatus current = o.getStatus();
		boolean valid = switch (current) {
		case PLACED -> next == OrderStatus.CANCELLED && role.equals("CUSTOMER");
		case ACCEPTED -> next == OrderStatus.READY && role.equals("RESTAURANT");
		case READY -> next == OrderStatus.PICKED_UP && role.equals("RIDER")
				&& deliveries.findByOrderId(id).map(d -> d.getRiderId() != null).orElse(false);
		case PICKED_UP -> next == OrderStatus.DELIVERED && role.equals("RIDER");
		default -> false;
		};
		if (!valid)
			throw Core.conflict("Invalid or unauthorized status transition");
		o.setStatus(next);
		History h = new History();
		h.setOrderId(id);
		h.setStatus(next);
		histories.save(h);
		if (next == OrderStatus.DELIVERED) {
			Delivery d = deliveries.findByOrderId(id).orElseThrow(Core::missing);
			Rider r = riders.lock(d.getRiderId()).orElseThrow(Core::missing);
			d.setCompletedAt(Instant.now());
			r.setActiveDeliveries(r.getActiveDeliveries() - 1);
			if (r.getLastSeen() != null && r.getLastSeen().isAfter(Instant.now().minusSeconds(60)))
				r.setStatus(RiderStatus.AVAILABLE);
		}
		OrderView response = orderService.view(o);
		tracking.afterCommit(id, "status", response);
		tracking.publishEtaAfterCommit(id);
		return response;
	}

	/**
	 * Payment is the only route from PLACED to ACCEPTED. Caller must hold the order
	 * lock.
	 */
	@Transactional
	public void paymentAccepted(Order o) {
		if (o.getStatus() != OrderStatus.PLACED)
			return;
		o.setStatus(OrderStatus.ACCEPTED);
		History h = new History();
		h.setOrderId(o.getOrderId());
		h.setStatus(o.getStatus());
		histories.save(h);
		tracking.afterCommit(o.getOrderId(), "status", orderService.view(o));
		tracking.publishEtaAfterCommit(o.getOrderId());
	}
}