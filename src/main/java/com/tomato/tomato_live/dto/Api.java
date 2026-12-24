package com.tomato.tomato_live.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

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

	public record Register(@NotBlank @Email String email, @NotBlank @Size(min = 10) String password, @NotNull Role role,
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

	public record OrderView(Long orderId, OrderStatus status, BigDecimal totalAmount, Long restaurantId, Long riderId,
			Instant createdAt) {
	}

	public record OfferView(@JsonProperty("offer_id") Long offerId, @JsonProperty("order_id") Long orderId,
			Instant expiresAt) {
	}

	public record OffersView(List<OfferView> offers) {
	}

	public record Ask(@Positive Long orderId, @NotBlank String question) {
	}

	public record Answer(String answer, OrderView order) {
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

	public record Actor(Long id, String token, int riderCapacity) {
	}

	public record Actors(List<Actor> riders, List<Actor> restaurants, List<Actor> customers) {
	}

	public record Webhook(@JsonProperty("event_id") @NotBlank String eventId,
			@JsonProperty("order_id") @NotNull Long orderId, @NotBlank String status) {
	}

	public record Error(String code, String message, Instant timestamp) {
	}
}