package com.tomato.tomato_live;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;

import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.server.ResponseStatusException;

import com.tomato.tomato_live.controller.WorkflowController;
import com.tomato.tomato_live.dto.Api.DemoPayment;
import com.tomato.tomato_live.dto.Api.DemoPaymentStatus;
import com.tomato.tomato_live.dto.Api.Login;
import com.tomato.tomato_live.dto.Api.Register;
import com.tomato.tomato_live.dto.Api.Token;
import com.tomato.tomato_live.entity.Domain.Customer;
import com.tomato.tomato_live.entity.Domain.Role;
import com.tomato.tomato_live.entity.Domain.User;
import com.tomato.tomato_live.payment.PaymentWorkflow;
import com.tomato.tomato_live.repository.Store.Customers;
import com.tomato.tomato_live.repository.Store.Menu;
import com.tomato.tomato_live.repository.Store.Restaurants;
import com.tomato.tomato_live.repository.Store.Riders;
import com.tomato.tomato_live.repository.Store.Users;
import com.tomato.tomato_live.security.SecurityConfig.Tokens;
import com.tomato.tomato_live.service.Core.ActorsService;
import com.tomato.tomato_live.service.Core.OrdersService;

import jakarta.validation.Validation;

class AuthAndPaymentDemoTest {

	@Test
	void registerPasswordShorterThanFourIsRejectedByValidation() {
		var validator = Validation.buildDefaultValidatorFactory().getValidator();
		Register req = new Register("a@example.com", "123", Role.CUSTOMER, null, null, null);
		assertTrue(validator.validate(req).stream().anyMatch(v -> "password".equals(v.getPropertyPath().toString())));
	}

	@Test
	void registerPasswordWithFourCharsPassesValidation() {
		var validator = Validation.buildDefaultValidatorFactory().getValidator();
		Register req = new Register("a@example.com", "1234", Role.CUSTOMER, null, null, null);
		assertTrue(validator.validate(req).stream().noneMatch(v -> "password".equals(v.getPropertyPath().toString())));
	}

	@Test
	void loginNormalizesEmailAndReturnsActorToken() {
		Users users = mock(Users.class);
		Customers customers = mock(Customers.class);
		Restaurants restaurants = mock(Restaurants.class);
		Riders riders = mock(Riders.class);
		Menu menu = mock(Menu.class);
		PasswordEncoder passwords = mock(PasswordEncoder.class);
		Tokens tokens = mock(Tokens.class);
		ActorsService service = new ActorsService(users, customers, restaurants, riders, menu, passwords, tokens, 2);

		User user = new User();
		user.setId(11L);
		user.setEmail("demo@example.com");
		user.setPasswordHash("hash");
		user.setRole(Role.CUSTOMER);
		Customer customer = new Customer();
		customer.setId(99L);

		when(users.findByEmail("demo@example.com")).thenReturn(Optional.of(user));
		when(passwords.matches("pass4", "hash")).thenReturn(true);
		when(customers.findByUserId(11L)).thenReturn(Optional.of(customer));
		when(tokens.issue(user)).thenReturn("jwt-token");

		Token token = service.login(new Login("Demo@Example.com", "pass4"));
		assertEquals("jwt-token", token.token());
		assertEquals(99L, token.actorId());
		assertEquals("CUSTOMER", token.role());
	}

	@Test
	void loginRejectsInvalidCredentials() {
		Users users = mock(Users.class);
		Customers customers = mock(Customers.class);
		Restaurants restaurants = mock(Restaurants.class);
		Riders riders = mock(Riders.class);
		Menu menu = mock(Menu.class);
		PasswordEncoder passwords = mock(PasswordEncoder.class);
		Tokens tokens = mock(Tokens.class);
		ActorsService service = new ActorsService(users, customers, restaurants, riders, menu, passwords, tokens, 2);

		when(users.findByEmail("missing@example.com")).thenReturn(Optional.empty());
		ResponseStatusException ex = assertThrows(ResponseStatusException.class,
				() -> service.login(new Login("missing@example.com", "bad")));
		assertEquals(HttpStatus.UNAUTHORIZED, ex.getStatusCode());
	}

	@Test
	void demoPaymentEndpointUsesOrderAuthorizationAndWorkflowSimulation() {
		PaymentWorkflow workflow = mock(PaymentWorkflow.class);
		OrdersService orders = mock(OrdersService.class);
		WorkflowController.PaymentsApi api = new WorkflowController.PaymentsApi(workflow, orders, true);
		Jwt jwt = Jwt.withTokenValue("t").header("alg", "none").subject("42").claim("role", "CUSTOMER").build();

		Map<String, String> response = api.demo(jwt, new DemoPayment(7L, DemoPaymentStatus.SUCCESS));
		verify(orders).get(42L, "CUSTOMER", 7L);
		verify(workflow).simulateForOrder(7L, DemoPaymentStatus.SUCCESS);
		assertEquals("processed", response.get("status"));
		assertEquals("7", response.get("order_id"));
	}

	@Test
	void demoPaymentEndpointReturnsForbiddenWhenDisabled() {
		PaymentWorkflow workflow = mock(PaymentWorkflow.class);
		OrdersService orders = mock(OrdersService.class);
		WorkflowController.PaymentsApi api = new WorkflowController.PaymentsApi(workflow, orders, false);
		Jwt jwt = Jwt.withTokenValue("t").header("alg", "none").subject("42").claim("role", "CUSTOMER").build();

		ResponseStatusException ex = assertThrows(ResponseStatusException.class,
				() -> api.demo(jwt, new DemoPayment(7L, DemoPaymentStatus.SUCCESS)));
		assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
		verify(orders, never()).get(42L, "CUSTOMER", 7L);
		verify(workflow, never()).simulateForOrder(7L, DemoPaymentStatus.SUCCESS);
	}

	@Test
	void demoPaymentEndpointRejectsUnauthorizedRole() {
		PaymentWorkflow workflow = mock(PaymentWorkflow.class);
		OrdersService orders = mock(OrdersService.class);
		WorkflowController.PaymentsApi api = new WorkflowController.PaymentsApi(workflow, orders, true);
		Jwt jwt = Jwt.withTokenValue("t").header("alg", "none").subject("42").claim("role", "RESTAURANT").build();

		ResponseStatusException ex = assertThrows(ResponseStatusException.class,
				() -> api.demo(jwt, new DemoPayment(7L, DemoPaymentStatus.SUCCESS)));
		assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
		verify(workflow, never()).simulateForOrder(7L, DemoPaymentStatus.SUCCESS);
	}

	@Test
	void demoPaymentEndpointRejectsCustomerPayingAnotherCustomersOrder() {
		PaymentWorkflow workflow = mock(PaymentWorkflow.class);
		OrdersService orders = mock(OrdersService.class);
		WorkflowController.PaymentsApi api = new WorkflowController.PaymentsApi(workflow, orders, true);
		Jwt jwt = Jwt.withTokenValue("t").header("alg", "none").subject("42").claim("role", "CUSTOMER").build();
		when(orders.get(42L, "CUSTOMER", 77L)).thenThrow(new ResponseStatusException(HttpStatus.FORBIDDEN, "Not your resource"));

		ResponseStatusException ex = assertThrows(ResponseStatusException.class,
				() -> api.demo(jwt, new DemoPayment(77L, DemoPaymentStatus.SUCCESS)));
		assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
		verify(workflow, never()).simulateForOrder(77L, DemoPaymentStatus.SUCCESS);
	}
}
