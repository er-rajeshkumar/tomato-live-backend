package com.tomato.tomato_live.config;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.web.server.ResponseStatusException;

import com.tomato.tomato_live.dto.Api.Actor;
import com.tomato.tomato_live.dto.Api.Actors;
import com.tomato.tomato_live.dto.Api.Location;
import com.tomato.tomato_live.dto.Api.MenuCreate;
import com.tomato.tomato_live.dto.Api.Provision;
import com.tomato.tomato_live.dto.Api.Register;
import com.tomato.tomato_live.dto.Api.Token;
import com.tomato.tomato_live.entity.Domain.Rider;
import com.tomato.tomato_live.entity.Domain.Role;
import com.tomato.tomato_live.entity.Domain.User;
import com.tomato.tomato_live.repository.Store.Riders;
import com.tomato.tomato_live.repository.Store.Users;
import com.tomato.tomato_live.security.SecurityConfig.Tokens;
import com.tomato.tomato_live.service.Core.ActorsService;
import com.tomato.tomato_live.tracking.RiderTracker;

@Configuration
public class Provisioning {
	@Bean
	ApplicationRunner admin(Users users, PasswordEncoder passwords, @Value("${ADMIN_EMAIL:}") String email,
			@Value("${ADMIN_PASSWORD:}") String password) {
		return args -> {
			if (email.isBlank() || password.isBlank())
				return;
			if (password.length() < 10)
				throw new IllegalStateException("ADMIN_PASSWORD must be at least 10 characters");
			if (users.findByEmail(email.toLowerCase(java.util.Locale.ROOT)).isEmpty()) {
				User user = new User();
				user.setEmail(email.toLowerCase(java.util.Locale.ROOT));
				user.setPasswordHash(passwords.encode(password));
				user.setRole(Role.ADMIN);
				users.save(user);
			}
		};
	}

	@org.springframework.stereotype.Service
	public static class Eval {
		private final boolean enabled;
		private final String secret;
		private final ActorsService actors;
		private final Riders riders;
		private final RiderTracker tracker;
		private final JwtDecoder decoder;

		public Eval(@Value("${app.eval-enabled}") boolean enabled, @Value("${EVAL_TOKEN:}") String secret,
				ActorsService actors, Riders riders, RiderTracker tracker, JwtDecoder decoder) {
			this.enabled = enabled;
			this.secret = secret;
			this.actors = actors;
			this.riders = riders;
			this.tracker = tracker;
			this.decoder = decoder;
		}

		public Actors provision(String header, Provision req) {
			if (!enabled)
				throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Not found");
			if (secret.length() < 32 || header == null || !MessageDigest
					.isEqual(secret.getBytes(StandardCharsets.UTF_8), header.getBytes(StandardCharsets.UTF_8)))
				throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Evaluation access denied");
			List<Actor> riderActors = new ArrayList<>(), restaurantActors = new ArrayList<>(),
					customerActors = new ArrayList<>();
			for (int i = 0; i < req.restaurants(); i++) {
				Token token = actors.register(new Register(randomEmail(), randomPassword(), Role.RESTAURANT,
						"Evaluation Restaurant " + i, req.near().lat(), req.near().lng()));
				actors.addMenu(userId(token), new MenuCreate("Evaluation meal", new BigDecimal("12.50")));
				restaurantActors.add(new Actor(token.actorId(), token.token(), 0));
			}
			for (int i = 0; i < req.customers(); i++) {
				Token token = actors
						.register(new Register(randomEmail(), randomPassword(), Role.CUSTOMER, null, null, null));
				customerActors.add(new Actor(token.actorId(), token.token(), 0));
			}
			for (int i = 0; i < req.riders(); i++) {
				Token token = actors
						.register(new Register(randomEmail(), randomPassword(), Role.RIDER, null, null, null));
				Rider r = riders.findById(token.actorId()).orElseThrow();
				r.setCapacity(req.riderCapacity());
				riders.save(r);
				double lat = req.near().lat() + i * 0.00001, lng = req.near().lng() + i * 0.00001;
				tracker.ping(userId(token), token.actorId(), new Location(Math.min(90, lat), Math.min(180, lng)));
				riderActors.add(new Actor(token.actorId(), token.token(), req.riderCapacity()));
			}
			return new Actors(riderActors, restaurantActors, customerActors);
		}

		private Long userId(Token token) {
			return Tokens.userId(decoder.decode(token.token()));
		}

		private String randomEmail() {
			return UUID.randomUUID() + "@eval.invalid";
		}

		private String randomPassword() {
			return UUID.randomUUID().toString() + UUID.randomUUID();
		}
	}
}