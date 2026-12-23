package com.tomato.tomato_live.entity;

import java.math.BigDecimal;
import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Related records use foreign-key IDs rather than eagerly loaded object graphs.
 */
public final class Domain {
	private Domain() {
	}

	public enum Role {
		CUSTOMER, RESTAURANT, RIDER, ADMIN
	}

	public enum PaymentStatus {
		PENDING, SUCCESS, FAILED, REFUNDED
	}

	public enum RiderStatus {
		AVAILABLE, BUSY, OFFLINE
	}

	public enum OfferStatus {
		PENDING, ACCEPTED, EXPIRED, REJECTED
	}

	@Entity
	@Table(name = "users")
	public static class User {
		@Id
		@GeneratedValue(strategy = GenerationType.IDENTITY)
		private Long id;
		@Column(nullable = false, unique = true, length = 190)
		private String email;
		@Column(name = "password_hash", nullable = false)
		private String passwordHash;
		@Enumerated(EnumType.STRING)
		@Column(nullable = false)
		private Role role;
		@Column(name = "created_at", nullable = false)
		private Instant createdAt = Instant.now();

		public Long getId() {
			return id;
		}

		public void setId(Long id) {
			this.id = id;
		}

		public String getEmail() {
			return email;
		}

		public void setEmail(String email) {
			this.email = email;
		}

		public String getPasswordHash() {
			return passwordHash;
		}

		public void setPasswordHash(String passwordHash) {
			this.passwordHash = passwordHash;
		}

		public Role getRole() {
			return role;
		}

		public void setRole(Role role) {
			this.role = role;
		}

		public Instant getCreatedAt() {
			return createdAt;
		}

		public void setCreatedAt(Instant createdAt) {
			this.createdAt = createdAt;
		}
	}

	@Entity
	@Table(name = "customers")
	public static class Customer {
		@Id
		@GeneratedValue(strategy = GenerationType.IDENTITY)
		private Long id;
		@Column(name = "user_id", nullable = false, unique = true)
		private Long userId;

		public Long getId() {
			return id;
		}

		public void setId(Long id) {
			this.id = id;
		}

		public Long getUserId() {
			return userId;
		}

		public void setUserId(Long userId) {
			this.userId = userId;
		}
	}

	@Entity
	@Table(name = "restaurants")
	public static class Restaurant {
		@Id
		@GeneratedValue(strategy = GenerationType.IDENTITY)
		private Long id;
		@Column(name = "user_id", nullable = false, unique = true)
		private Long userId;
		@Column(nullable = false)
		private String name;
		@Column(nullable = false)
		private double lat;
		@Column(nullable = false)
		private double lng;

		public Long getId() {
			return id;
		}

		public void setId(Long id) {
			this.id = id;
		}

		public Long getUserId() {
			return userId;
		}

		public void setUserId(Long userId) {
			this.userId = userId;
		}

		public String getName() {
			return name;
		}

		public void setName(String name) {
			this.name = name;
		}

		public double getLat() {
			return lat;
		}

		public void setLat(double lat) {
			this.lat = lat;
		}

		public double getLng() {
			return lng;
		}

		public void setLng(double lng) {
			this.lng = lng;
		}
	}

	@Entity
	@Table(name = "menu_items")
	public static class MenuItem {
		@Id
		@GeneratedValue(strategy = GenerationType.IDENTITY)
		private Long id;
		@Column(name = "restaurant_id", nullable = false)
		private Long restaurantId;
		@Column(nullable = false)
		private String name;
		@Column(nullable = false, precision = 12, scale = 2)
		private BigDecimal price;
		@Column(nullable = false)
		private boolean active = true;

		public Long getId() {
			return id;
		}

		public void setId(Long id) {
			this.id = id;
		}

		public Long getRestaurantId() {
			return restaurantId;
		}

		public void setRestaurantId(Long restaurantId) {
			this.restaurantId = restaurantId;
		}

		public String getName() {
			return name;
		}

		public void setName(String name) {
			this.name = name;
		}

		public BigDecimal getPrice() {
			return price;
		}

		public void setPrice(BigDecimal price) {
			this.price = price;
		}

		public boolean isActive() {
			return active;
		}

		public void setActive(boolean active) {
			this.active = active;
		}
	}

	@Entity(name = "Rider")
	@Table(name = "riders")
	public static class Rider {
		@Id
		@GeneratedValue(strategy = GenerationType.IDENTITY)
		private Long id;
		@Column(name = "user_id", nullable = false, unique = true)
		private Long userId;
		@Enumerated(EnumType.STRING)
		@Column(nullable = false)
		private RiderStatus status = RiderStatus.OFFLINE;
		@Column(nullable = false)
		private int capacity;
		@Column(name = "active_deliveries", nullable = false)
		private int activeDeliveries;
		@Column(name = "last_seen")
		private Instant lastSeen;

		public Long getId() {
			return id;
		}

		public void setId(Long id) {
			this.id = id;
		}

		public Long getUserId() {
			return userId;
		}

		public void setUserId(Long userId) {
			this.userId = userId;
		}

		public RiderStatus getStatus() {
			return status;
		}

		public void setStatus(RiderStatus status) {
			this.status = status;
		}

		public int getCapacity() {
			return capacity;
		}

		public void setCapacity(int capacity) {
			this.capacity = capacity;
		}

		public int getActiveDeliveries() {
			return activeDeliveries;
		}

		public void setActiveDeliveries(int activeDeliveries) {
			this.activeDeliveries = activeDeliveries;
		}

		public Instant getLastSeen() {
			return lastSeen;
		}

		public void setLastSeen(Instant lastSeen) {
			this.lastSeen = lastSeen;
		}
	}

	@Entity
	@Table(name = "rider_locations")
	public static class RiderLocation {
		@Id
		@Column(name = "rider_id")
		private Long riderId;
		@Column(nullable = false)
		private double lat;
		@Column(nullable = false)
		private double lng;
		@Column(name = "updated_at", nullable = false)
		private Instant updatedAt;

		public Long getRiderId() {
			return riderId;
		}

		public void setRiderId(Long riderId) {
			this.riderId = riderId;
		}

		public double getLat() {
			return lat;
		}

		public void setLat(double lat) {
			this.lat = lat;
		}

		public double getLng() {
			return lng;
		}

		public void setLng(double lng) {
			this.lng = lng;
		}

		public Instant getUpdatedAt() {
			return updatedAt;
		}

		public void setUpdatedAt(Instant updatedAt) {
			this.updatedAt = updatedAt;
		}
	}

	@Entity
	@Table(name = "order_items")
	public static class OrderItem {
		@Id
		@GeneratedValue(strategy = GenerationType.IDENTITY)
		private Long id;
		@Column(name = "order_id", nullable = false)
		private Long orderId;
		@Column(name = "menu_item_id", nullable = false)
		private Long menuItemId;
		@Column(nullable = false)
		private int quantity;
		@Column(name = "unit_price", nullable = false, precision = 12, scale = 2)
		private BigDecimal unitPrice;

		public Long getId() {
			return id;
		}

		public void setId(Long id) {
			this.id = id;
		}

		public Long getOrderId() {
			return orderId;
		}

		public void setOrderId(Long orderId) {
			this.orderId = orderId;
		}

		public Long getMenuItemId() {
			return menuItemId;
		}

		public void setMenuItemId(Long menuItemId) {
			this.menuItemId = menuItemId;
		}

		public int getQuantity() {
			return quantity;
		}

		public void setQuantity(int quantity) {
			this.quantity = quantity;
		}

		public BigDecimal getUnitPrice() {
			return unitPrice;
		}

		public void setUnitPrice(BigDecimal unitPrice) {
			this.unitPrice = unitPrice;
		}
	}

	@Entity
	@Table(name = "order_status_history")
	public static class History {
		@Id
		@GeneratedValue(strategy = GenerationType.IDENTITY)
		private Long id;
		@Column(name = "order_id", nullable = false)
		private Long orderId;
		@Enumerated(EnumType.STRING)
		@Column(nullable = false)
		private com.tomato.tomato_live.enums.OrderStatus status;
		@Column(name = "changed_at", nullable = false)
		private Instant changedAt = Instant.now();

		public Long getId() {
			return id;
		}

		public void setId(Long id) {
			this.id = id;
		}

		public Long getOrderId() {
			return orderId;
		}

		public void setOrderId(Long orderId) {
			this.orderId = orderId;
		}

		public com.tomato.tomato_live.enums.OrderStatus getStatus() {
			return status;
		}

		public void setStatus(com.tomato.tomato_live.enums.OrderStatus status) {
			this.status = status;
		}

		public Instant getChangedAt() {
			return changedAt;
		}

		public void setChangedAt(Instant changedAt) {
			this.changedAt = changedAt;
		}
	}

	@Entity
	@Table(name = "payments")
	public static class Payment {
		@Id
		@GeneratedValue(strategy = GenerationType.IDENTITY)
		private Long id;
		@Column(name = "order_id", nullable = false, unique = true)
		private Long orderId;
		@Enumerated(EnumType.STRING)
		@Column(nullable = false)
		private PaymentStatus status = PaymentStatus.PENDING;

		public Long getId() {
			return id;
		}

		public void setId(Long id) {
			this.id = id;
		}

		public Long getOrderId() {
			return orderId;
		}

		public void setOrderId(Long orderId) {
			this.orderId = orderId;
		}

		public PaymentStatus getStatus() {
			return status;
		}

		public void setStatus(PaymentStatus status) {
			this.status = status;
		}
	}

	@Entity
	@Table(name = "payment_events")
	public static class PaymentEvent {
		@Id
		@Column(name = "event_id", length = 128)
		private String eventId;
		@Column(name = "order_id", nullable = false)
		private Long orderId;
		@Enumerated(EnumType.STRING)
		@Column(nullable = false)
		private PaymentStatus status;
		@Column(name = "received_at", nullable = false)
		private Instant receivedAt = Instant.now();

		public String getEventId() {
			return eventId;
		}

		public void setEventId(String eventId) {
			this.eventId = eventId;
		}

		public Long getOrderId() {
			return orderId;
		}

		public void setOrderId(Long orderId) {
			this.orderId = orderId;
		}

		public PaymentStatus getStatus() {
			return status;
		}

		public void setStatus(PaymentStatus status) {
			this.status = status;
		}

		public Instant getReceivedAt() {
			return receivedAt;
		}

		public void setReceivedAt(Instant receivedAt) {
			this.receivedAt = receivedAt;
		}
	}

	@Entity(name = "Delivery")
	@Table(name = "deliveries")
	public static class Delivery {
		@Id
		@GeneratedValue(strategy = GenerationType.IDENTITY)
		private Long id;
		@Column(name = "order_id", nullable = false, unique = true)
		private Long orderId;
		@Column(name = "rider_id")
		private Long riderId;
		@Column(name = "assigned_at")
		private Instant assignedAt;
		@Column(name = "completed_at")
		private Instant completedAt;

		public Long getId() {
			return id;
		}

		public void setId(Long id) {
			this.id = id;
		}

		public Long getOrderId() {
			return orderId;
		}

		public void setOrderId(Long orderId) {
			this.orderId = orderId;
		}

		public Long getRiderId() {
			return riderId;
		}

		public void setRiderId(Long riderId) {
			this.riderId = riderId;
		}

		public Instant getAssignedAt() {
			return assignedAt;
		}

		public void setAssignedAt(Instant assignedAt) {
			this.assignedAt = assignedAt;
		}

		public Instant getCompletedAt() {
			return completedAt;
		}

		public void setCompletedAt(Instant completedAt) {
			this.completedAt = completedAt;
		}
	}

	@Entity
	@Table(name = "delivery_offers")
	public static class DeliveryOffer {
		@Id
		@GeneratedValue(strategy = GenerationType.IDENTITY)
		private Long id;
		@Column(name = "order_id", nullable = false)
		private Long orderId;
		@Column(name = "rider_id", nullable = false)
		private Long riderId;
		@Enumerated(EnumType.STRING)
		@Column(nullable = false)
		private OfferStatus status = OfferStatus.PENDING;
		@Column(name = "expires_at", nullable = false)
		private Instant expiresAt;
		@Column(name = "created_at", nullable = false)
		private Instant createdAt = Instant.now();

		public Long getId() {
			return id;
		}

		public void setId(Long id) {
			this.id = id;
		}

		public Long getOrderId() {
			return orderId;
		}

		public void setOrderId(Long orderId) {
			this.orderId = orderId;
		}

		public Long getRiderId() {
			return riderId;
		}

		public void setRiderId(Long riderId) {
			this.riderId = riderId;
		}

		public OfferStatus getStatus() {
			return status;
		}

		public void setStatus(OfferStatus status) {
			this.status = status;
		}

		public Instant getExpiresAt() {
			return expiresAt;
		}

		public void setExpiresAt(Instant expiresAt) {
			this.expiresAt = expiresAt;
		}

		public Instant getCreatedAt() {
			return createdAt;
		}

		public void setCreatedAt(Instant createdAt) {
			this.createdAt = createdAt;
		}
	}
}