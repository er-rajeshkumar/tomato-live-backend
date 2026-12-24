package com.tomato.tomato_live.service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.tomato.tomato_live.dto.Api.CreateOrder;
import com.tomato.tomato_live.dto.Api.Line;
import com.tomato.tomato_live.dto.Api.Login;
import com.tomato.tomato_live.dto.Api.MenuCreate;
import com.tomato.tomato_live.dto.Api.MenuUpdate;
import com.tomato.tomato_live.dto.Api.MenuView;
import com.tomato.tomato_live.dto.Api.OrderView;
import com.tomato.tomato_live.dto.Api.Register;
import com.tomato.tomato_live.dto.Api.RestaurantDetail;
import com.tomato.tomato_live.dto.Api.RestaurantView;
import com.tomato.tomato_live.dto.Api.Token;
import com.tomato.tomato_live.entity.Domain.Customer;
import com.tomato.tomato_live.entity.Domain.Delivery;
import com.tomato.tomato_live.entity.Domain.History;
import com.tomato.tomato_live.entity.Domain.MenuItem;
import com.tomato.tomato_live.entity.Domain.OrderItem;
import com.tomato.tomato_live.entity.Domain.Payment;
import com.tomato.tomato_live.entity.Domain.Restaurant;
import com.tomato.tomato_live.entity.Domain.Rider;
import com.tomato.tomato_live.entity.Domain.Role;
import com.tomato.tomato_live.entity.Domain.User;
import com.tomato.tomato_live.entity.Order;
import com.tomato.tomato_live.enums.OrderStatus;
import com.tomato.tomato_live.repository.Store.Customers;
import com.tomato.tomato_live.repository.Store.Deliveries;
import com.tomato.tomato_live.repository.Store.Histories;
import com.tomato.tomato_live.repository.Store.Items;
import com.tomato.tomato_live.repository.Store.Menu;
import com.tomato.tomato_live.repository.Store.Orders;
import com.tomato.tomato_live.repository.Store.Payments;
import com.tomato.tomato_live.repository.Store.Restaurants;
import com.tomato.tomato_live.repository.Store.Riders;
import com.tomato.tomato_live.repository.Store.Users;
import com.tomato.tomato_live.security.SecurityConfig.Tokens;

public final class Core {
	private Core() {
	}

	public static ResponseStatusException bad(String message) {
		return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
	}

	public static ResponseStatusException conflict(String message) {
		return new ResponseStatusException(HttpStatus.CONFLICT, message);
	}

	public static ResponseStatusException forbidden() {
		return new ResponseStatusException(HttpStatus.FORBIDDEN, "Not your resource");
	}

	public static ResponseStatusException missing() {
		return new ResponseStatusException(HttpStatus.NOT_FOUND, "Not found");
	}

	@Service
	public static class ActorsService {
		private final Users users;
		private final Customers customers;
		private final Restaurants restaurants;
		private final Riders riders;
		private final Menu menu;
		private final PasswordEncoder passwords;
		private final Tokens tokens;
		private final int defaultCapacity;

		public ActorsService(Users users, Customers customers, Restaurants restaurants, Riders riders, Menu menu,
				PasswordEncoder passwords, Tokens tokens, @Value("${app.rider-capacity}") int defaultCapacity) {
			this.users = users;
			this.customers = customers;
			this.restaurants = restaurants;
			this.riders = riders;
			this.menu = menu;
			this.passwords = passwords;
			this.tokens = tokens;
			this.defaultCapacity = defaultCapacity;
		}

		@Transactional
		public Token register(Register input) {
			if (input.role() == Role.ADMIN)
				throw forbidden();
			if (input.role() == Role.RESTAURANT
					&& (input.name() == null || input.name().isBlank() || input.lat() == null || input.lng() == null
							|| Math.abs(input.lat()) > 90 || Math.abs(input.lng()) > 180))
				throw bad("Restaurant name and coordinates required");
			User u = new User();
			u.setEmail(input.email().toLowerCase(java.util.Locale.ROOT));
			u.setPasswordHash(passwords.encode(input.password()));
			u.setRole(input.role());
			users.saveAndFlush(u);
			Long id;
			switch (input.role()) {
			case CUSTOMER -> {
				Customer c = new Customer();
				c.setUserId(u.getId());
				id = customers.save(c).getId();
			}
			case RESTAURANT -> {
				Restaurant r = new Restaurant();
				r.setUserId(u.getId());
				r.setName(input.name());
				r.setLat(input.lat());
				r.setLng(input.lng());
				id = restaurants.save(r).getId();
			}
			case RIDER -> {
				Rider r = new Rider();
				r.setUserId(u.getId());
				r.setCapacity(defaultCapacity);
				id = riders.save(r).getId();
			}
			default -> throw forbidden();
			}
			return new Token(tokens.issue(u), id, u.getRole().name());
		}

		public Token login(Login input) {
			User u = users.findByEmail(input.email().toLowerCase(java.util.Locale.ROOT))
					.orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials"));
			if (!passwords.matches(input.password(), u.getPasswordHash()))
				throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials");
			Long id = switch (u.getRole()) {
			case CUSTOMER -> customers.findByUserId(u.getId()).orElseThrow(Core::missing).getId();
			case RESTAURANT -> restaurants.findByUserId(u.getId()).orElseThrow(Core::missing).getId();
			case RIDER -> riders.findByUserId(u.getId()).orElseThrow(Core::missing).getId();
			case ADMIN -> u.getId();
			};
			return new Token(tokens.issue(u), id, u.getRole().name());
		}

		public Long customer(Long userId) {
			return customers.findByUserId(userId).orElseThrow(Core::forbidden).getId();
		}

		public Long restaurant(Long userId) {
			return restaurants.findByUserId(userId).orElseThrow(Core::forbidden).getId();
		}

		public Long rider(Long userId) {
			return riders.findByUserId(userId).orElseThrow(Core::forbidden).getId();
		}

		@Transactional
		public MenuView addMenu(Long userId, MenuCreate request) {
			MenuItem item = new MenuItem();
			item.setRestaurantId(restaurant(userId));
			item.setName(request.name());
			item.setPrice(request.price().setScale(2, java.math.RoundingMode.HALF_UP));
			return toMenuView(menu.save(item));
		}

		@Transactional
		public MenuView updateMenu(Long userId, Long itemId, MenuUpdate request) {
			MenuItem item = ownedMenuItem(userId, itemId);
			item.setName(request.name());
			item.setPrice(request.price().setScale(2, java.math.RoundingMode.HALF_UP));
			return toMenuView(menu.save(item));
		}

		@Transactional
		public MenuView deactivateMenu(Long userId, Long itemId) {
			MenuItem item = ownedMenuItem(userId, itemId);
			item.setActive(false);
			return toMenuView(menu.save(item));
		}

		public List<MenuView> menu(Long restaurantId) {
			if (!restaurants.existsById(restaurantId))
				throw missing();
			return menu.findByRestaurantIdAndActiveTrue(restaurantId).stream().map(this::toMenuView).toList();
		}

		public List<RestaurantView> restaurants(int page, int size) {
			int boundedPage = Math.max(0, page);
			int boundedSize = Math.min(100, Math.max(1, size));
			return restaurants.findAll(PageRequest.of(boundedPage, boundedSize)).stream()
					.map(r -> new RestaurantView(r.getId(), r.getName(), r.getLat(), r.getLng())).toList();
		}

		public RestaurantDetail restaurantDetail(Long id) {
			Restaurant restaurant = restaurants.findById(id).orElseThrow(Core::missing);
			List<MenuView> activeMenu = menu.findByRestaurantIdAndActiveTrue(id).stream().map(this::toMenuView).toList();
			return new RestaurantDetail(restaurant.getId(), restaurant.getName(), restaurant.getLat(), restaurant.getLng(),
					activeMenu);
		}

		private MenuView toMenuView(MenuItem item) {
			return new MenuView(item.getId(), item.getRestaurantId(), item.getName(), item.getPrice(), item.isActive());
		}

		private MenuItem ownedMenuItem(Long userId, Long itemId) {
			Long restaurantId = restaurant(userId);
			MenuItem item = menu.findById(itemId).orElseThrow(Core::missing);
			if (!restaurantId.equals(item.getRestaurantId()))
				throw forbidden();
			return item;
		}
	}

	@Service
	public static class OrdersService {
		private final Orders orders;
		private final Restaurants restaurants;
		private final Menu menu;
		private final Items items;
		private final Payments payments;
		private final Deliveries deliveries;
		private final Histories histories;
		private final ActorsService actors;

		public OrdersService(Orders orders, Restaurants restaurants, Menu menu, Items items, Payments payments,
				Deliveries deliveries, Histories histories, ActorsService actors) {
			this.orders = orders;
			this.restaurants = restaurants;
			this.menu = menu;
			this.items = items;
			this.payments = payments;
			this.deliveries = deliveries;
			this.histories = histories;
			this.actors = actors;
		}

		public String fingerprint(CreateOrder input) {
			try {
				String normalized = input.restaurantId() + ":"
						+ input.items().stream().map(l -> l.menuItemId() + "x" + l.quantity()).sorted().toList();
				return HexFormat.of().formatHex(
						MessageDigest.getInstance("SHA-256").digest(normalized.getBytes(StandardCharsets.UTF_8)));
			} catch (java.security.NoSuchAlgorithmException ex) {
				throw new IllegalStateException(ex);
			}
		}

		@Transactional(readOnly = true)
		public OrderView retry(Long userId, String key, CreateOrder request) {
			Order prior = orders.findByCustomerIdAndIdempotencyKey(actors.customer(userId), key)
					.orElseThrow(() -> Core.conflict("Request conflicts with existing data"));
			if (!prior.getRequestHash().equals(fingerprint(request)))
				throw Core.conflict("Idempotency key reused with different request");
			return view(prior);
		}

		@Transactional
		public OrderView create(Long userId, String key, CreateOrder request) {
			Long customerId = actors.customer(userId);
			if (key == null || key.isBlank() || key.length() > 128)
				throw bad("Idempotency-Key required (max 128 characters)");
			String hash = fingerprint(request);
			var old = orders.findByCustomerIdAndIdempotencyKey(customerId, key);
			if (old.isPresent()) {
				if (!old.get().getRequestHash().equals(hash))
					throw conflict("Idempotency key reused with different request");
				return view(old.get());
			}
			if (!restaurants.existsById(request.restaurantId()))
				throw missing();
			BigDecimal total = BigDecimal.ZERO;
			for (Line line : request.items()) {
				MenuItem product = menu.findById(line.menuItemId()).orElseThrow(Core::missing);
				if (!product.isActive() || !product.getRestaurantId().equals(request.restaurantId()))
					throw bad("Invalid menu item");
				total = total.add(product.getPrice().multiply(BigDecimal.valueOf(line.quantity())));
			}
			Order order = new Order();
			order.setCustomerId(customerId);
			order.setRestaurantId(request.restaurantId());
			order.setStatus(OrderStatus.PLACED);
			order.setTotalAmount(total);
			order.setIdempotencyKey(key);
			order.setRequestHash(hash);
			orders.saveAndFlush(order);
			for (Line line : request.items()) {
				MenuItem product = menu.findById(line.menuItemId()).orElseThrow(Core::missing);
				OrderItem item = new OrderItem();
				item.setOrderId(order.getOrderId());
				item.setMenuItemId(product.getId());
				item.setQuantity(line.quantity());
				item.setUnitPrice(product.getPrice());
				items.save(item);
			}
			Payment payment = new Payment();
			payment.setOrderId(order.getOrderId());
			payments.save(payment);
			History history = new History();
			history.setOrderId(order.getOrderId());
			history.setStatus(OrderStatus.PLACED);
			histories.save(history);
			return view(order);
		}

		public OrderView view(Order order) {
			return new OrderView(order.getOrderId(), order.getStatus(), order.getTotalAmount(), order.getRestaurantId(),
					deliveries.findByOrderId(order.getOrderId()).map(Delivery::getRiderId).orElse(null),
					order.getCreatedAt().toInstant(java.time.ZoneOffset.UTC));
		}

		@Transactional(readOnly = true)
		public OrderView get(Long user, String role, Long id) {
			Order o = orders.findById(id).orElseThrow(Core::missing);
			authorize(user, role, o);
			return view(o);
		}

		public void authorize(Long user, String role, Order o) {
			boolean allowed = switch (role) {
			case "ADMIN" -> true;
			case "CUSTOMER" -> o.getCustomerId().equals(actors.customer(user));
			case "RESTAURANT" -> o.getRestaurantId().equals(actors.restaurant(user));
			case "RIDER" -> deliveries.findByOrderId(o.getOrderId()).map(d -> actors.rider(user).equals(d.getRiderId()))
					.orElse(false);
			default -> false;
			};
			if (!allowed)
				throw forbidden();
		}

		@Transactional(readOnly = true)
		public List<OrderView> mine(Long user) {
			return orders.findByCustomerIdOrderByCreatedAtDesc(actors.customer(user), PageRequest.of(0, 50)).stream()
					.map(this::view).toList();
		}

		@Transactional(readOnly = true)
		public List<OrderView> incoming(Long user) {
			return orders.findByRestaurantIdOrderByCreatedAtDesc(actors.restaurant(user), PageRequest.of(0, 50))
					.stream().map(this::view).toList();
		}
	}
}