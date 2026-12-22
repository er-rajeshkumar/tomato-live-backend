package com.tomato.tomato_live.entity;

import java.math.BigDecimal;
import java.time.Instant;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

/** Related records use foreign-key IDs rather than eagerly loaded object graphs. */
public final class Domain {
    private Domain() { }
    public enum Role { CUSTOMER, RESTAURANT, RIDER, ADMIN }
    public enum PaymentStatus { PENDING, SUCCESS, FAILED, REFUNDED }
    public enum RiderStatus { AVAILABLE, BUSY, OFFLINE }
    public enum OfferStatus { PENDING, ACCEPTED, EXPIRED, REJECTED }

    @Entity @Table(name="users") @Getter @Setter
    public static class User {
        @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
        @Column(nullable=false, unique=true, length=190) private String email;
        @Column(name="password_hash", nullable=false) private String passwordHash;
        @Enumerated(EnumType.STRING) @Column(nullable=false) private Role role;
        @Column(name="created_at", nullable=false) private Instant createdAt = Instant.now();
    }
    @Entity @Table(name="customers") @Getter @Setter
    public static class Customer {
        @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
        @Column(name="user_id", nullable=false, unique=true) private Long userId;
    }
    @Entity @Table(name="restaurants") @Getter @Setter
    public static class Restaurant {
        @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
        @Column(name="user_id", nullable=false, unique=true) private Long userId;
        @Column(nullable=false) private String name;
        @Column(nullable=false) private double lat;
        @Column(nullable=false) private double lng;
    }
    @Entity @Table(name="menu_items") @Getter @Setter
    public static class MenuItem {
        @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
        @Column(name="restaurant_id", nullable=false) private Long restaurantId;
        @Column(nullable=false) private String name;
        @Column(nullable=false, precision=12, scale=2) private BigDecimal price;
        @Column(nullable=false) private boolean active = true;
    }
    @Entity(name="Rider") @Table(name="riders") @Getter @Setter
    public static class Rider {
        @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
        @Column(name="user_id", nullable=false, unique=true) private Long userId;
        @Enumerated(EnumType.STRING) @Column(nullable=false) private RiderStatus status = RiderStatus.OFFLINE;
        @Column(nullable=false) private int capacity;
        @Column(name="active_deliveries", nullable=false) private int activeDeliveries;
        @Column(name="last_seen") private Instant lastSeen;
    }
    @Entity @Table(name="rider_locations") @Getter @Setter
    public static class RiderLocation {
        @Id @Column(name="rider_id") private Long riderId;
        @Column(nullable=false) private double lat;
        @Column(nullable=false) private double lng;
        @Column(name="updated_at", nullable=false) private Instant updatedAt;
    }
    @Entity @Table(name="order_items") @Getter @Setter
    public static class OrderItem {
        @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
        @Column(name="order_id", nullable=false) private Long orderId;
        @Column(name="menu_item_id", nullable=false) private Long menuItemId;
        @Column(nullable=false) private int quantity;
        @Column(name="unit_price", nullable=false, precision=12, scale=2) private BigDecimal unitPrice;
    }
    @Entity @Table(name="order_status_history") @Getter @Setter
    public static class History {
        @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
        @Column(name="order_id", nullable=false) private Long orderId;
        @Enumerated(EnumType.STRING) @Column(nullable=false) private com.tomato.tomato_live.enums.OrderStatus status;
        @Column(name="changed_at", nullable=false) private Instant changedAt = Instant.now();
    }
    @Entity @Table(name="payments") @Getter @Setter
    public static class Payment {
        @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
        @Column(name="order_id", nullable=false, unique=true) private Long orderId;
        @Enumerated(EnumType.STRING) @Column(nullable=false) private PaymentStatus status = PaymentStatus.PENDING;
    }
    @Entity @Table(name="payment_events") @Getter @Setter
    public static class PaymentEvent {
        @Id @Column(name="event_id", length=128) private String eventId;
        @Column(name="order_id", nullable=false) private Long orderId;
        @Enumerated(EnumType.STRING) @Column(nullable=false) private PaymentStatus status;
        @Column(name="received_at", nullable=false) private Instant receivedAt = Instant.now();
    }
    @Entity(name="Delivery") @Table(name="deliveries") @Getter @Setter
    public static class Delivery {
        @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
        @Column(name="order_id", nullable=false, unique=true) private Long orderId;
        @Column(name="rider_id") private Long riderId;
        @Column(name="assigned_at") private Instant assignedAt;
        @Column(name="completed_at") private Instant completedAt;
    }
    @Entity @Table(name="delivery_offers") @Getter @Setter
    public static class DeliveryOffer {
        @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
        @Column(name="order_id", nullable=false) private Long orderId;
        @Column(name="rider_id", nullable=false) private Long riderId;
        @Enumerated(EnumType.STRING) @Column(nullable=false) private OfferStatus status = OfferStatus.PENDING;
        @Column(name="expires_at", nullable=false) private Instant expiresAt;
        @Column(name="created_at", nullable=false) private Instant createdAt = Instant.now();
    }
}