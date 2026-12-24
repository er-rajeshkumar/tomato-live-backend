package com.tomato.tomato_live.controller;

import java.util.List;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.tomato.tomato_live.dto.Api.CreateOrder;
import com.tomato.tomato_live.dto.Api.Login;
import com.tomato.tomato_live.dto.Api.MenuCreate;
import com.tomato.tomato_live.dto.Api.MenuUpdate;
import com.tomato.tomato_live.dto.Api.MenuView;
import com.tomato.tomato_live.dto.Api.OrderView;
import com.tomato.tomato_live.dto.Api.Register;
import com.tomato.tomato_live.dto.Api.RestaurantDetail;
import com.tomato.tomato_live.dto.Api.RestaurantView;
import com.tomato.tomato_live.dto.Api.StatusChange;
import com.tomato.tomato_live.dto.Api.Token;
import com.tomato.tomato_live.security.SecurityConfig.Tokens;
import com.tomato.tomato_live.service.Core.ActorsService;
import com.tomato.tomato_live.service.Core.OrdersService;
import com.tomato.tomato_live.service.Lifecycle;
import com.tomato.tomato_live.service.Tracking;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;

public final class CoreController {
	private CoreController() {
	}

	@RestController
	@RequestMapping("/api/auth")
	public static class Auth {
		private final ActorsService actors;

		public Auth(ActorsService actors) {
			this.actors = actors;
		}

		@PostMapping("/register")
		@ResponseStatus(HttpStatus.CREATED)
		public Token register(@Valid @RequestBody Register request) {
			return actors.register(request);
		}

		@PostMapping("/login")
		public Token login(@Valid @RequestBody Login request) {
			return actors.login(request);
		}
	}

	@RestController
	@SecurityRequirement(name = "bearerAuth")
	public static class OrdersApi {
		private final OrdersService orders;
		private final Lifecycle lifecycle;
		private final Tracking tracking;

		public OrdersApi(OrdersService orders, Lifecycle lifecycle, Tracking tracking) {
			this.orders = orders;
			this.lifecycle = lifecycle;
			this.tracking = tracking;
		}

		@PostMapping("/api/orders")
		@PreAuthorize("hasRole('CUSTOMER')")
		@ResponseStatus(HttpStatus.CREATED)
		public OrderView create(@AuthenticationPrincipal Jwt jwt, @RequestHeader("Idempotency-Key") String key,
				@Valid @RequestBody CreateOrder req) {
			try {
				return orders.create(Tokens.userId(jwt), key, req);
			} catch (DataIntegrityViolationException ex) {
				// A concurrent retry may have won the database unique-key race.
				return orders.retry(Tokens.userId(jwt), key, req);
			}
		}

		@GetMapping("/api/orders/{id}")
		public OrderView get(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
			return orders.get(Tokens.userId(jwt), jwt.getClaimAsString("role"), id);
		}

		@GetMapping("/api/orders")
		@PreAuthorize("hasRole('CUSTOMER')")
		public List<OrderView> mine(@AuthenticationPrincipal Jwt jwt) {
			return orders.mine(Tokens.userId(jwt));
		}

		@GetMapping("/api/restaurants/orders")
		@PreAuthorize("hasRole('RESTAURANT')")
		public List<OrderView> incoming(@AuthenticationPrincipal Jwt jwt) {
			return orders.incoming(Tokens.userId(jwt));
		}

		@PostMapping("/api/orders/{id}/status")
		public OrderView status(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
				@Valid @RequestBody StatusChange req) {
			return lifecycle.change(Tokens.userId(jwt), jwt.getClaimAsString("role"), id, req.status());
		}

		@GetMapping(value = "/api/orders/{id}/track", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
		public SseEmitter track(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
			return tracking.subscribe(Tokens.userId(jwt), jwt.getClaimAsString("role"), id);
		}
	}

	@RestController
	@SecurityRequirement(name = "bearerAuth")
	public static class RestaurantsApi {
		private final ActorsService actors;

		public RestaurantsApi(ActorsService actors) {
			this.actors = actors;
		}

		@GetMapping("/api/restaurants")
		public List<RestaurantView> list(@RequestParam(defaultValue = "0") int page,
				@RequestParam(defaultValue = "20") int size) {
			return actors.restaurants(page, size);
		}

		@GetMapping("/api/restaurants/{id}")
		public RestaurantDetail detail(@PathVariable Long id) {
			return actors.restaurantDetail(id);
		}
	}

	@RestController
	@SecurityRequirement(name = "bearerAuth")
	public static class MenuApi {
		private final ActorsService actors;

		public MenuApi(ActorsService actors) {
			this.actors = actors;
		}

		@PostMapping("/api/restaurants/menu")
		@PreAuthorize("hasRole('RESTAURANT')")
		public MenuView create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody MenuCreate req) {
			return actors.addMenu(Tokens.userId(jwt), req);
		}

		@PutMapping("/api/restaurants/menu/{id}")
		@PreAuthorize("hasRole('RESTAURANT')")
		public MenuView update(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
				@Valid @RequestBody MenuUpdate req) {
			return actors.updateMenu(Tokens.userId(jwt), id, req);
		}

		@PostMapping("/api/restaurants/menu/{id}/deactivate")
		@PreAuthorize("hasRole('RESTAURANT')")
		public MenuView deactivate(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
			return actors.deactivateMenu(Tokens.userId(jwt), id);
		}

		@GetMapping("/api/restaurants/{id}/menu")
		public List<MenuView> list(@PathVariable Long id) {
			return actors.menu(id);
		}
	}
}