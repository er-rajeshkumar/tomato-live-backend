package com.tomato.tomato_live;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.tomato_live.dispatch.Dispatch.Handler;
import com.tomato.tomato_live.dto.Api.CreateOrder;
import com.tomato.tomato_live.dto.Api.Line;
import com.tomato.tomato_live.dto.Api.Location;
import com.tomato.tomato_live.dto.Api.MenuCreate;
import com.tomato.tomato_live.dto.Api.Register;
import com.tomato.tomato_live.dto.Api.Token;
import com.tomato.tomato_live.entity.Domain.DeliveryOffer;
import com.tomato.tomato_live.entity.Domain.OfferStatus;
import com.tomato.tomato_live.entity.Domain.Role;
import com.tomato.tomato_live.payment.PaymentWorkflow;
import com.tomato.tomato_live.repository.Store.Deliveries;
import com.tomato.tomato_live.repository.Store.Offers;
import com.tomato.tomato_live.service.Core.ActorsService;
import com.tomato.tomato_live.service.Core.OrdersService;
import com.tomato.tomato_live.tracking.RiderTracker;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class ApiIntegrationTest {
	@Container
	static MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.4").withDatabaseName("tomato_live");
	@Container
	static GenericContainer<?> redis = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

	@DynamicPropertySource
	static void config(DynamicPropertyRegistry props) {
		props.add("spring.datasource.url", mysql::getJdbcUrl);
		props.add("spring.datasource.username", mysql::getUsername);
		props.add("spring.datasource.password", mysql::getPassword);
		props.add("spring.data.redis.host", redis::getHost);
		props.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
		props.add("app.jwt-secret", () -> "integration-only-32-byte-jwt-key-change-me");
		props.add("app.webhook-secret", () -> "test-only-hmac-key");
	}

	@Autowired
	MockMvc mvc;
	@Autowired
	ObjectMapper json;
	@Autowired
	Handler dispatch;
	@Autowired
	Offers offers;
	@Autowired
	Deliveries deliveries;
	@Autowired
	JwtDecoder decoder;
	@Autowired
	ActorsService actors;
	@Autowired
	OrdersService orderService;
	@Autowired
	PaymentWorkflow paymentWorkflow;
	@Autowired
	RiderTracker riderTracker;

	private JsonNode postJson(String url, String body, String token) throws Exception {
		var req = post(url).contentType(MediaType.APPLICATION_JSON).content(body);
		if (token != null)
			req.header("Authorization", "Bearer " + token);
		return json.readTree(
				mvc.perform(req).andExpect(status().is2xxSuccessful()).andReturn().getResponse().getContentAsString());
	}

	private JsonNode register(String role, String name) throws Exception {
		String email = "e" + java.util.UUID.randomUUID() + "@example.org";
		return postJson("/api/auth/register", json.writeValueAsString(java.util.Map.of("role", role, "email", email,
				"password", "test-password-123", "name", name, "lat", 28.6139, "lng", 77.2090)), null);
	}

	@Test
	void publicRestaurantBrowseEndpointsReturnExpectedData() throws Exception {
		JsonNode restaurantA = register("RESTAURANT", "Kitchen A");
		JsonNode restaurantB = register("RESTAURANT", "Kitchen B");
		String restaurantToken = restaurantA.get("token").asText();
		long restaurantId = restaurantA.get("actorId").asLong();

		mvc.perform(post("/api/restaurants/menu").header("Authorization", "Bearer " + restaurantToken)
				.contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Paneer Bowl\",\"price\":9.75}"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.id").isNumber())
				.andExpect(jsonPath("$.restaurantId").value(restaurantId)).andExpect(jsonPath("$.active").value(true));

		JsonNode listed = json.readTree(mvc.perform(get("/api/restaurants")).andExpect(status().isOk()).andReturn()
				.getResponse().getContentAsString());
		java.util.Set<Long> ids = new java.util.HashSet<>();
		listed.forEach(node -> ids.add(node.get("id").asLong()));
		assertTrue(ids.contains(restaurantA.get("actorId").asLong()));
		assertTrue(ids.contains(restaurantB.get("actorId").asLong()));

		mvc.perform(get("/api/restaurants/" + restaurantId)).andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(restaurantId)).andExpect(jsonPath("$.name").value("Kitchen A"))
				.andExpect(jsonPath("$.menu[0].name").value("Paneer Bowl"));

		mvc.perform(get("/api/restaurants/" + restaurantId + "/menu")).andExpect(status().isOk())
				.andExpect(jsonPath("$[0].restaurantId").value(restaurantId))
				.andExpect(jsonPath("$[0].price").value(9.75));

		mvc.perform(get("/api/restaurants/999999/menu")).andExpect(status().isNotFound());
		mvc.perform(get("/api/restaurants/orders")).andExpect(status().isUnauthorized());
	}

	@Test
	void restaurantCanUpdateAndDeactivateOwnMenuOnly() throws Exception {
		JsonNode restaurantA = register("RESTAURANT", "Kitchen A");
		JsonNode restaurantB = register("RESTAURANT", "Kitchen B");
		String tokenA = restaurantA.get("token").asText();
		String tokenB = restaurantB.get("token").asText();
		long restaurantAId = restaurantA.get("actorId").asLong();

		long menuId = json.readTree(mvc.perform(post("/api/restaurants/menu").header("Authorization", "Bearer " + tokenA)
				.contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Wrap\",\"price\":8.00}"))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("id").asLong();

		mvc.perform(put("/api/restaurants/menu/" + menuId).header("Authorization", "Bearer " + tokenA)
				.contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Wrap XL\",\"price\":9.25}"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Wrap XL"))
				.andExpect(jsonPath("$.price").value(9.25)).andExpect(jsonPath("$.active").value(true));

		mvc.perform(put("/api/restaurants/menu/" + menuId).header("Authorization", "Bearer " + tokenB)
				.contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Hack\",\"price\":1.00}"))
				.andExpect(status().isForbidden());

		mvc.perform(post("/api/restaurants/menu/" + menuId + "/deactivate").header("Authorization", "Bearer " + tokenB))
				.andExpect(status().isForbidden());

		mvc.perform(post("/api/restaurants/menu/" + menuId + "/deactivate").header("Authorization", "Bearer " + tokenA))
				.andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));

		mvc.perform(get("/api/restaurants/" + restaurantAId + "/menu")).andExpect(status().isOk())
				.andExpect(jsonPath("$").isArray()).andExpect(jsonPath("$.length()").value(0));
	}

	@Test
	void orderPaymentOfferAndSseWorkEndToEnd() throws Exception {
		JsonNode restaurant = register("RESTAURANT", "Kitchen"), customer = register("CUSTOMER", "Guest"),
				rider = register("RIDER", "Rider");
		String restaurantToken = restaurant.get("token").asText(), customerToken = customer.get("token").asText(),
				riderToken = rider.get("token").asText();
		long restaurantId = restaurant.get("actorId").asLong(), riderId = rider.get("actorId").asLong();
		long product = postJson("/api/restaurants/menu", "{\"name\":\"Meal\",\"price\":7.25}", restaurantToken)
				.get("id").asLong();
		mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content("{}"))
				.andExpect(status().isUnauthorized());
		String request = "{\"restaurantId\":" + restaurantId + ",\"items\":[{\"menuItemId\":" + product
				+ ",\"quantity\":2}]}";
		var create = post("/api/orders").header("Authorization", "Bearer " + customerToken)
				.header("Idempotency-Key", "replay-1").contentType(MediaType.APPLICATION_JSON).content(request);
		long orderId = json.readTree(
				mvc.perform(create).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString())
				.get("id").asLong();
		mvc.perform(post("/api/orders").header("Authorization", "Bearer " + customerToken)
				.header("Idempotency-Key", "replay-1").contentType(MediaType.APPLICATION_JSON).content(request))
				.andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(orderId));
		mvc.perform(get("/api/orders/" + orderId).header("Authorization", "Bearer " + restaurantToken))
				.andExpect(status().isOk());
		String event = "{\"id\":\"paid-" + orderId
				+ "\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":" + orderId
				+ ",\"amount\":14.50}}";
		byte[] raw = event.getBytes(StandardCharsets.UTF_8);
		long timestamp = Instant.now().getEpochSecond();
		Mac mac = Mac.getInstance("HmacSHA256");
		mac.init(new SecretKeySpec("test-only-hmac-key".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
		mac.update((timestamp + ".").getBytes(StandardCharsets.UTF_8));
		String signature = "t=" + timestamp + ",v1=" + HexFormat.of().formatHex(mac.doFinal(raw));
		mvc.perform(post("/api/payments/webhook").header("X-Signature", signature).content(raw))
				.andExpect(status().isOk());
		mvc.perform(post("/api/payments/webhook").header("X-Signature", signature).content(raw))
				.andExpect(status().isOk());
		mvc.perform(get("/api/orders/" + orderId).header("Authorization", "Bearer " + customerToken))
				.andExpect(jsonPath("$.status").value("ACCEPTED")).andExpect(jsonPath("$.id").value(orderId))
				.andExpect(jsonPath("$.total").value(14.50));
		mvc.perform(post("/api/orders/" + orderId + "/status").header("Authorization", "Bearer " + restaurantToken)
				.contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"READY\"}"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.status").value("READY"));
		mvc.perform(post("/api/riders/" + riderId + "/location").header("Authorization", "Bearer " + riderToken)
				.contentType(MediaType.APPLICATION_JSON).content("{\"lat\":28.6139,\"lng\":77.2090}"))
				.andExpect(status().isNoContent());
		dispatch.offerNext(orderId);
		long offerId = json.readTree(
				mvc.perform(get("/api/riders/" + riderId + "/offers").header("Authorization", "Bearer " + riderToken))
						.andExpect(status().isOk()).andExpect(jsonPath("$.offers[0].offer_id").isNumber())
						.andExpect(jsonPath("$.offers[0].order_id").value(orderId))
						.andExpect(jsonPath("$.offers[0].expiresAt").doesNotExist()).andReturn().getResponse()
						.getContentAsString())
				.get("offers").get(0).get("offer_id").asLong();
		mvc.perform(post("/api/riders/" + riderId + "/offers/" + offerId + "/accept").header("Authorization",
				"Bearer " + riderToken)).andExpect(status().isOk());
		mvc.perform(post("/api/riders/" + riderId + "/offers/" + offerId + "/accept").header("Authorization",
				"Bearer " + riderToken)).andExpect(status().isConflict());
		mvc.perform(get("/api/orders/" + orderId + "/track").header("Authorization", "Bearer " + customerToken)
				.accept(MediaType.TEXT_EVENT_STREAM)).andExpect(request().asyncStarted());
	}

	@Test
	void concurrentRidersCannotBothClaimTheSameOrder() throws Exception {
		JsonNode restaurant = register("RESTAURANT", "Kitchen"), customer = register("CUSTOMER", "Guest");
		JsonNode rider1 = register("RIDER", "Rider 1"), rider2 = register("RIDER", "Rider 2");
		long restaurantId = restaurant.get("actorId").asLong();
		long product = postJson("/api/restaurants/menu", "{\"name\":\"Food\",\"price\":10}",
				restaurant.get("token").asText()).get("id").asLong();
		String request = "{\"restaurantId\":" + restaurantId + ",\"items\":[{\"menuItemId\":" + product
				+ ",\"quantity\":1}]}";
		long orderId = json
				.readTree(mvc
						.perform(post("/api/orders").header("Authorization", "Bearer " + customer.get("token").asText())
								.header("Idempotency-Key", java.util.UUID.randomUUID().toString())
								.contentType(MediaType.APPLICATION_JSON).content(request))
						.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString())
				.get("id").asLong();
		String body = "{\"id\":\"race-" + orderId
				+ "\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":" + orderId
				+ ",\"amount\":10.00}}";
		long now = Instant.now().getEpochSecond();
		Mac mac = Mac.getInstance("HmacSHA256");
		mac.init(new SecretKeySpec("test-only-hmac-key".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
		mac.update((now + ".").getBytes(StandardCharsets.UTF_8));
		mvc.perform(post("/api/payments/webhook")
				.header("X-Signature",
						"t=" + now + ",v1="
								+ HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8))))
				.content(body)).andExpect(status().isOk());
		mvc.perform(post("/api/orders/" + orderId + "/status")
				.header("Authorization", "Bearer " + restaurant.get("token").asText())
				.contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"READY\"}"))
				.andExpect(status().isOk());
		var offersForRiders = new java.util.ArrayList<Long>();
		for (JsonNode actor : java.util.List.of(rider1, rider2)) {
			long riderId = actor.get("actorId").asLong();
			mvc.perform(post("/api/riders/" + riderId + "/location")
					.header("Authorization", "Bearer " + actor.get("token").asText())
					.contentType(MediaType.APPLICATION_JSON).content("{\"lat\":28.6139,\"lng\":77.2090}"))
					.andExpect(status().isNoContent());
			DeliveryOffer offer = new DeliveryOffer();
			offer.setOrderId(orderId);
			offer.setRiderId(riderId);
			offer.setExpiresAt(Instant.now().plusSeconds(30));
			offersForRiders.add(offers.save(offer).getId());
		}
		long user1 = Long.parseLong(decoder.decode(rider1.get("token").asText()).getSubject());
		long user2 = Long.parseLong(decoder.decode(rider2.get("token").asText()).getSubject());
		var pool = Executors.newFixedThreadPool(2);
		try {
			CountDownLatch start = new CountDownLatch(1);
			var a = pool.submit(() -> {
				start.await();
				try {
					dispatch.accept(user1, rider1.get("actorId").asLong(), offersForRiders.get(0));
					return true;
				} catch (RuntimeException e) {
					return false;
				}
			});
			var b = pool.submit(() -> {
				start.await();
				try {
					dispatch.accept(user2, rider2.get("actorId").asLong(), offersForRiders.get(1));
					return true;
				} catch (RuntimeException e) {
					return false;
				}
			});
			start.countDown();
			assertNotEquals(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS));
			assertNotNull(deliveries.findByOrderId(orderId).orElseThrow().getRiderId());
		} finally {
			pool.shutdownNow();
		}
	}

	@Test
	@EnabledIfEnvironmentVariable(named = "RUN_SIMULATION", matches = "true")
	void simulateTwoHundredOrdersAndOneHundredRiders() throws Exception {
		String suffix = java.util.UUID.randomUUID().toString();
		Token restaurant = actors.register(new Register("restaurant-" + suffix + "@test.invalid",
				"simulation-only-password", Role.RESTAURANT, "Sim restaurant", 28.6139, 77.209));
		Token customer = actors.register(new Register("customer-" + suffix + "@test.invalid",
				"simulation-only-password", Role.CUSTOMER, null, null, null));
		long restaurantUser = Long.parseLong(decoder.decode(restaurant.token()).getSubject());
		long customerUser = Long.parseLong(decoder.decode(customer.token()).getSubject());
		long menuItem = actors.addMenu(restaurantUser, new MenuCreate("Meal", new java.math.BigDecimal("10.00")))
				.id();
		var users = new java.util.HashMap<Long, Long>();
		for (int i = 0; i < 100; i++) {
			Token rider = actors.register(new Register("rider-" + i + "-" + suffix + "@test.invalid",
					"simulation-only-password", Role.RIDER, null, null, null));
			long riderUser = Long.parseLong(decoder.decode(rider.token()).getSubject());
			users.put(rider.actorId(), riderUser);
			riderTracker.ping(riderUser, rider.actorId(), new Location(28.6139 + i * 0.00001, 77.209));
		}
		for (int i = 0; i < 200; i++) {
			if (i % 20 == 0)
				for (var actor : users.entrySet())
					riderTracker.ping(actor.getValue(), actor.getKey(), new Location(28.6139, 77.209));
			long id = orderService.create(customerUser, "sim-" + suffix + "-" + i,
					new CreateOrder(restaurant.actorId(), java.util.List.of(new Line(menuItem, 1)))).orderId();
			byte[] body = ("{\"id\":\"sim-" + suffix + "-" + i
					+ "\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":" + id
					+ ",\"amount\":10.00}}")
					.getBytes(StandardCharsets.UTF_8);
			long now = Instant.now().getEpochSecond();
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec("test-only-hmac-key".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
			mac.update((now + ".").getBytes(StandardCharsets.UTF_8));
			paymentWorkflow.receive("t=" + now + ",v1=" + HexFormat.of().formatHex(mac.doFinal(body)), body);
			mvc.perform(post("/api/orders/" + id + "/status")
					.header("Authorization", "Bearer " + restaurant.token())
					.contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"READY\"}"))
					.andExpect(status().isOk());
			dispatch.offerNext(id);
			DeliveryOffer pending = offers.findFirstByOrderIdAndStatus(id, OfferStatus.PENDING).orElseThrow();
			assertEquals(id, dispatch.accept(users.get(pending.getRiderId()), pending.getRiderId(), pending.getId()));
			assertNotNull(deliveries.findByOrderId(id).orElseThrow().getRiderId());
		}
	}

	@Test
	void concurrentIdenticalRequestsProduceOnlyOneOrder() throws Exception {
		JsonNode restaurant = register("RESTAURANT", "Kitchen"), customer = register("CUSTOMER", "Guest");
		long restaurantId = restaurant.get("actorId").asLong();
		long product = postJson("/api/restaurants/menu", "{\"name\":\"Food\",\"price\":10}",
				restaurant.get("token").asText()).get("id").asLong();
		String request = "{\"restaurantId\":" + restaurantId + ",\"items\":[{\"menuItemId\":" + product
				+ ",\"quantity\":1}]}";
		String token = customer.get("token").asText(), key = java.util.UUID.randomUUID().toString();
		var pool = Executors.newFixedThreadPool(2);
		try {
			CountDownLatch start = new CountDownLatch(1);
			java.util.concurrent.Callable<Long> submit = () -> {
				start.await();
				return json.readTree(mvc
						.perform(post("/api/orders").header("Authorization", "Bearer " + token)
								.header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON)
								.content(request))
						.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id")
						.asLong();
			};
			var first = pool.submit(submit);
			var second = pool.submit(submit);
			start.countDown();
			assertEquals(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS));
		} finally {
			pool.shutdownNow();
		}
	}

	@Test
	void evalProvisioningIsUnavailableWhenDisabled() throws Exception {
		mvc.perform(post("/api/eval/actors").contentType(MediaType.APPLICATION_JSON)
				.content("{\"riders\":1,\"restaurants\":1,\"customers\":1,\"near\":{\"lat\":28.6139,\"lng\":77.2090},\"rider_capacity\":2}"))
				.andExpect(status().isNotFound());
	}

	@Test
	void webhookRejectsInvalidSignatureForNestedPayload() throws Exception {
		String body = "{\"id\":\"evt-invalid\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":1,\"amount\":10.00}}";
		mvc.perform(post("/api/payments/webhook").header("X-Signature", "t=1,v1=" + "0".repeat(64)).content(body))
				.andExpect(status().isUnauthorized());
	}
}