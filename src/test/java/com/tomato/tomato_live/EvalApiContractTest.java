package com.tomato.tomato_live;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.tomato_live.config.Provisioning.Eval;
import com.tomato.tomato_live.controller.ExtrasController.EvalApi;
import com.tomato.tomato_live.dto.Api.Actors;
import com.tomato.tomato_live.dto.Api.BasicActor;
import com.tomato.tomato_live.dto.Api.Nearby;
import com.tomato.tomato_live.dto.Api.Provision;
import com.tomato.tomato_live.dto.Api.RiderActor;

class EvalApiContractTest {
	private final Eval eval = mock(Eval.class);
	private final EvalApi api = new EvalApi(eval);
	private final ObjectMapper json = new ObjectMapper();

	@Test
	void acceptsProvisionRequestWithoutEvalTokenHeaderAndReturnsRequiredShape() throws Exception {
		Provision request = new Provision(1, 1, 1, new Nearby(28.6139, 77.2090), 2);
		when(eval.provision(eq(request))).thenReturn(new Actors(List.of(new RiderActor(1L, "jwt-r", 2)),
				List.of(new BasicActor(11L, "jwt-rest")), List.of(new BasicActor(21L, "jwt-cust"))));

		JsonNode body = json.valueToTree(api.provision(request));
		assertEquals(1L, body.at("/riders/0/id").asLong());
		assertEquals("jwt-r", body.at("/riders/0/token").asText());
		assertEquals(2, body.at("/riders/0/capacity").asInt());
		assertTrue(body.at("/riders/0/riderCapacity").isMissingNode());
		assertEquals(11L, body.at("/restaurants/0/id").asLong());
		assertEquals("jwt-rest", body.at("/restaurants/0/token").asText());
		assertTrue(body.at("/restaurants/0/capacity").isMissingNode());
		assertEquals(21L, body.at("/customers/0/id").asLong());
		assertEquals("jwt-cust", body.at("/customers/0/token").asText());
		assertTrue(body.at("/customers/0/capacity").isMissingNode());
		verify(eval).provision(eq(request));
	}

	@Test
	void returnsNotFoundWhenProvisioningIsDisabled() throws Exception {
		Provision request = new Provision(0, 0, 0, new Nearby(28.6139, 77.2090), 2);
		when(eval.provision(eq(request))).thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "Not found"));
		ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> api.provision(request));
		assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
	}
}
