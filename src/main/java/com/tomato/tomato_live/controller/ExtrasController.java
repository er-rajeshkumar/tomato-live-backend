package com.tomato.tomato_live.controller;

import java.util.List;
import java.util.Map;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.tomato.tomato_live.config.Provisioning.Eval;
import com.tomato.tomato_live.dto.Api.Actors;
import com.tomato.tomato_live.dto.Api.Answer;
import com.tomato.tomato_live.dto.Api.Ask;
import com.tomato.tomato_live.dto.Api.Provision;
import com.tomato.tomato_live.repository.Store.Users;
import com.tomato.tomato_live.security.SecurityConfig.Tokens;
import com.tomato.tomato_live.support.SupportService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;

public final class ExtrasController {
	private ExtrasController() {
	}

	@RestController
	@SecurityRequirement(name = "bearerAuth")
	public static class SupportApi {
		private final SupportService support;

		public SupportApi(SupportService support) {
			this.support = support;
		}

		@PostMapping("/api/support/ask")
		@PreAuthorize("hasRole('CUSTOMER')")
		public Answer ask(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody Ask req) {
			return support.ask(Tokens.userId(jwt), req);
		}
	}

	@RestController
	public static class EvalApi {
		private final Eval eval;

		public EvalApi(Eval eval) {
			this.eval = eval;
		}

		@Operation(summary = "Provision evaluation actors", description = "Disabled by default; requires EVAL_ENABLED=true and the X-Eval-Token environment secret.")
		@PostMapping("/api/eval/actors")
		public Actors provision(@RequestHeader(value = "X-Eval-Token", required = false) String token,
				@Valid @RequestBody Provision req) {
			return eval.provision(token, req);
		}
	}

	@RestController
	@RequestMapping("/api/admin")
	@PreAuthorize("hasRole('ADMIN')")
	@SecurityRequirement(name = "bearerAuth")
	public static class AdminApi {
		private final Users users;

		public AdminApi(Users users) {
			this.users = users;
		}

		@GetMapping("/users")
		public List<Map<String, Object>> users() {
			return users.findAll(org.springframework.data.domain.PageRequest.of(0, 50)).stream()
					.map(u -> Map.<String, Object>of("id", u.getId(), "email", u.getEmail(), "role", u.getRole()))
					.toList();
		}
	}
}