package com.tomato.tomato_live.controller;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.tomato.tomato_live.dispatch.Dispatch.Handler;
import com.tomato.tomato_live.dto.Api.DemoPayment;
import com.tomato.tomato_live.dto.Api.DemoPaymentStatus;
import com.tomato.tomato_live.dto.Api.Location;
import com.tomato.tomato_live.dto.Api.OffersView;
import com.tomato.tomato_live.payment.PaymentWorkflow;
import com.tomato.tomato_live.security.SecurityConfig.Tokens;
import com.tomato.tomato_live.service.Core.OrdersService;
import com.tomato.tomato_live.tracking.RiderTracker;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;

public final class WorkflowController {
	private WorkflowController() {
	}

	@RestController
	public static class PaymentsApi {
		private final PaymentWorkflow payments;
		private final OrdersService orders;
		private final boolean demoEnabled;

		public PaymentsApi(PaymentWorkflow payments, OrdersService orders,
				@Value("${app.payment-demo-enabled:false}") boolean demoEnabled) {
			this.payments = payments;
			this.orders = orders;
			this.demoEnabled = demoEnabled;
		}

		@Operation(summary = "Payment provider webhook", description = "X-Signature: t=<unix seconds>,v1=<HMAC-SHA256 hex of timestamp + '.' + raw body>. Timestamp window: 5 minutes. Not JWT-authenticated.")
		@PostMapping("/api/payments/webhook")
		public Map<String, String> webhook(@RequestHeader(value = "X-Signature", required = false) String signature,
				@RequestBody byte[] raw) {
			payments.receive(signature, raw);
			return Map.of("status", "received");
		}

		@PostMapping("/api/payments/demo")
		@PreAuthorize("hasAnyRole('CUSTOMER','ADMIN')")
		public Map<String, String> demo(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody DemoPayment req) {
			if (!demoEnabled)
				throw new org.springframework.web.server.ResponseStatusException(HttpStatus.FORBIDDEN,
						"Demo payments are disabled");
			String role = jwt.getClaimAsString("role");
			if (!("CUSTOMER".equals(role) || "ADMIN".equals(role)))
				throw new org.springframework.web.server.ResponseStatusException(HttpStatus.FORBIDDEN, "Forbidden");
			orders.get(Tokens.userId(jwt), role, req.orderId());
			payments.simulateForOrder(req.orderId(), req.status());
			return Map.of("status", "processed", "order_id", req.orderId().toString(), "event_type",
					req.status() == DemoPaymentStatus.SUCCESS ? "payment.succeeded"
							: "payment.failed");
		}
	}

	@RestController
	@RequestMapping("/api/riders/{id}")
	@PreAuthorize("hasRole('RIDER')")
	@SecurityRequirement(name = "bearerAuth")
	public static class RidersApi {
		private final RiderTracker tracker;
		private final Handler dispatch;

		public RidersApi(RiderTracker tracker, Handler dispatch) {
			this.tracker = tracker;
			this.dispatch = dispatch;
		}

		@PostMapping("/location")
		@ResponseStatus(HttpStatus.NO_CONTENT)
		public void location(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
				@Valid @RequestBody Location body) {
			tracker.ping(Tokens.userId(jwt), id, body);
		}

		@GetMapping("/offers")
		public OffersView offers(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
			return new OffersView(dispatch.list(Tokens.userId(jwt), id));
		}

		@PostMapping("/offers/{offerId}/accept")
		public Map<String, Long> accept(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
				@PathVariable Long offerId) {
			return Map.of("order_id", dispatch.accept(Tokens.userId(jwt), id, offerId));
		}
	}
}