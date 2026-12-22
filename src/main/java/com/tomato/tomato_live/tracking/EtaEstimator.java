package com.tomato.tomato_live.tracking;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.tomato.tomato_live.dto.Api.EtaView;
import com.tomato.tomato_live.entity.Order;
import com.tomato.tomato_live.entity.Domain.Delivery;
import com.tomato.tomato_live.entity.Domain.Restaurant;
import com.tomato.tomato_live.entity.Domain.RiderLocation;
import com.tomato.tomato_live.enums.OrderStatus;
import com.tomato.tomato_live.repository.Store.Deliveries;
import com.tomato.tomato_live.repository.Store.Locations;
import com.tomato.tomato_live.repository.Store.Orders;
import com.tomato.tomato_live.repository.Store.Restaurants;

@Service
public class EtaEstimator {
    private static final double ASSUMED_SPEED_KMH = 20.0;

    private final Orders orders;
    private final Deliveries deliveries;
    private final Locations locations;
    private final Restaurants restaurants;

    public EtaEstimator(Orders orders, Deliveries deliveries, Locations locations, Restaurants restaurants) {
        this.orders = orders;
        this.deliveries = deliveries;
        this.locations = locations;
        this.restaurants = restaurants;
    }

    @Transactional(readOnly = true)
    public EtaView estimate(Long orderId) {
        Order order = orders.findById(orderId).orElse(null);
        if (order == null) return new EtaView(false, null, "Order not found");

        if (order.getStatus() == OrderStatus.DELIVERED || order.getStatus() == OrderStatus.CANCELLED) {
            return new EtaView(false, null, "Order is closed");
        }
        if (order.getStatus() == OrderStatus.PLACED) {
            return new EtaView(false, null, "Payment verification pending");
        }

        Delivery delivery = deliveries.findByOrderId(orderId).orElse(null);
        if (delivery == null || delivery.getRiderId() == null) {
            return new EtaView(false, null, "Rider not assigned yet");
        }

        if (order.getStatus() == OrderStatus.ACCEPTED) {
            return new EtaView(false, null, "Restaurant is still preparing the order");
        }
        if (order.getStatus() == OrderStatus.PICKED_UP) {
            return new EtaView(false, null, "ETA unavailable: customer destination is not stored");
        }

        RiderLocation rider = locations.findById(delivery.getRiderId()).orElse(null);
        Restaurant restaurant = restaurants.findById(order.getRestaurantId()).orElse(null);
        if (rider == null || restaurant == null) {
            return new EtaView(false, null, "Waiting for fresh rider location");
        }

        int minutes = Math.max(1, (int) Math.ceil(distanceKm(rider.getLat(), rider.getLng(), restaurant.getLat(), restaurant.getLng())
                / ASSUMED_SPEED_KMH * 60.0));
        return new EtaView(true, minutes, "Estimated minutes until pickup");
    }

    private static double distanceKm(double lat1, double lng1, double lat2, double lng2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return 6371.0 * c;
    }
}
