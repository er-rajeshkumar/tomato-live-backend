package com.tomato.tomato_live.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.tomato.tomato_live.entity.Domain.Role;
import com.tomato.tomato_live.enums.OrderStatus;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public final class Api {
	private Api() {
	}

	public record Register(@NotBlank @Email String email, @NotBlank @Size(min = 4) String password, @NotNull Role role,
			String name, Double lat, Double lng) {
	}

	public record Login(@NotBlank String email, @NotBlank String password) {
	}

	public record Token(String token, Long actorId, String role) {
	}

	public record MenuCreate(@NotBlank String name, @NotNull @DecimalMin("0.00") BigDecimal price) {
	}

	public record MenuUpdate(@NotBlank String name, @NotNull @DecimalMin("0.00") BigDecimal price) {
	}

	public record MenuView(Long id, Long restaurantId, String name, BigDecimal price, boolean active) {
	}

	public record RestaurantView(Long id, String name, Double lat, Double lng) {
	}

	public record RestaurantDetail(Long id, String name, Double lat, Double lng, List<MenuView> menu) {
	}

	public record Line(@NotNull @Positive Long menuItemId, @Positive int quantity) {
	}

	public record CreateOrder(@NotNull @Positive Long restaurantId, @NotEmpty List<@Valid Line> items) {
	}

	public record StatusChange(@NotNull OrderStatus status) {
	}

	public record Location(@NotNull @DecimalMin("-90") @DecimalMax("90") Double lat,
			@NotNull @DecimalMin("-180") @DecimalMax("180") Double lng) {
	}

	public record OrderView(@JsonProperty("id") Long orderId, OrderStatus status, @JsonProperty("total") BigDecimal totalAmount,
			Long restaurantId, Long riderId, Instant createdAt) {
		@JsonProperty("orderId")
		public Long legacyOrderId() {
			return orderId;
		}

		@JsonProperty("totalAmount")
		public BigDecimal legacyTotalAmount() {
			return totalAmount;
		}
	}

	public record OfferView(@JsonProperty("offer_id") Long offerId, @JsonProperty("order_id") Long orderId,
			@JsonIgnore Instant expiresAt) {
	}

	public record OffersView(List<OfferView> offers) {
	}

	public record Ask(@Positive Long orderId, @NotBlank String question) {
	}

	public enum DelayCategory {
		PAYMENT_DELAY, RESTAURANT_PREPARATION_DELAY, RIDER_ASSIGNMENT_DELAY, RIDER_PICKUP_DELAY, DELIVERY_DELAY, UNKNOWN
	}

	public record Answer(String answer, @JsonProperty("delay_category") DelayCategory delayCategory,
			@JsonProperty("order_status") OrderStatus orderStatus,
			@JsonProperty("payment_status") String paymentStatus, EtaView eta, OrderView order) {
	}

	public record Nearby(@NotNull @DecimalMin("-90") @DecimalMax("90") Double lat,
			@NotNull @DecimalMin("-180") @DecimalMax("180") Double lng) {
	}

	public record EtaView(boolean available, Integer minutes, String reason) {
	}

	public record Provision(@Min(0) @Max(200) int riders, @Min(0) @Max(200) int restaurants,
			@Min(0) @Max(200) int customers, @NotNull @Valid Nearby near,
			@JsonProperty("rider_capacity") @Min(1) @Max(10) int riderCapacity) {
	}

	public record RiderActor(Long id, String token, int capacity) {
	}

	public record BasicActor(Long id, String token) {
	}

	public record Actors(List<RiderActor> riders, List<BasicActor> restaurants, List<BasicActor> customers) {
	}

	public record WebhookData(@JsonProperty("order_id") @NotNull @Positive Long orderId,
			@NotNull @DecimalMin(value = "0.00", inclusive = true) BigDecimal amount) {
	}

	public record Webhook(@NotBlank String id, @NotBlank String type, @NotNull @Valid WebhookData data) {
	}

	public enum DemoPaymentStatus {
		SUCCESS, FAILED
	}

	public record DemoPayment(@JsonProperty("order_id") @NotNull @Positive Long orderId,
			@NotNull DemoPaymentStatus status) {
	}

	public record Error(String code, String message, Instant timestamp) {
	}
}