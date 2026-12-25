package com.tomato.tomato_live;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.tomato_live.dto.Api.Actors;
import com.tomato.tomato_live.dto.Api.BasicActor;
import com.tomato.tomato_live.dto.Api.OfferView;
import com.tomato.tomato_live.dto.Api.OffersView;
import com.tomato.tomato_live.dto.Api.OrderView;
import com.tomato.tomato_live.dto.Api.Provision;
import com.tomato.tomato_live.dto.Api.RiderActor;
import com.tomato.tomato_live.enums.OrderStatus;

class EvaluatorDtoContractTest {
	private final ObjectMapper json = new ObjectMapper();

	@Test
	void provisionRequestDeserializesRiderCapacityFromSnakeCase() throws Exception {
		String body = """
				{"riders":5,"restaurants":2,"customers":5,"near":{"lat":28.6139,"lng":77.2090},"rider_capacity":2}
				""";
		Provision provision = json.readValue(body, Provision.class);
		assertEquals(5, provision.riders());
		assertEquals(2, provision.restaurants());
		assertEquals(5, provision.customers());
		assertEquals(28.6139, provision.near().lat());
		assertEquals(77.2090, provision.near().lng());
		assertEquals(2, provision.riderCapacity());
	}

	@Test
	void actorsResponseUsesRequiredPropertyNames() throws Exception {
		Actors actors = new Actors(List.of(new RiderActor(1L, "jwt-r", 2)), List.of(new BasicActor(11L, "jwt-rest")),
				List.of(new BasicActor(21L, "jwt-cust")));
		JsonNode body = json.valueToTree(actors);
		assertEquals(2, body.at("/riders/0/capacity").asInt());
		assertTrue(body.at("/riders/0/riderCapacity").isMissingNode());
		assertEquals("jwt-rest", body.at("/restaurants/0/token").asText());
		assertTrue(body.at("/restaurants/0/capacity").isMissingNode());
		assertEquals("jwt-cust", body.at("/customers/0/token").asText());
		assertTrue(body.at("/customers/0/capacity").isMissingNode());
	}

	@Test
	void orderResponseContainsRequiredFields() throws Exception {
		OrderView view = new OrderView(10L, OrderStatus.PLACED, new BigDecimal("250.00"), 4L, null, null);
		JsonNode body = json.valueToTree(view);
		assertEquals(10L, body.at("/id").asLong());
		assertEquals("PLACED", body.at("/status").asText());
		assertEquals(250.00, body.at("/total").asDouble(), 0.0001);
	}

	@Test
	void offersResponseContainsOnlyRequiredFields() throws Exception {
		OffersView view = new OffersView(List.of(new OfferView(1L, 10L, null)));
		JsonNode body = json.valueToTree(view);
		assertEquals(1L, body.at("/offers/0/offer_id").asLong());
		assertEquals(10L, body.at("/offers/0/order_id").asLong());
		assertTrue(body.at("/offers/0/expiresAt").isMissingNode());
	}
}
