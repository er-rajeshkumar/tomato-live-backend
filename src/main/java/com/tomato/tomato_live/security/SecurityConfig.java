package com.tomato.tomato_live.security;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.tomato.tomato_live.entity.Domain.User;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {
	@Bean
	SecretKey jwtKey(@Value("${app.jwt-secret}") String value) {
		byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
		if (bytes.length < 32)
			throw new IllegalStateException("JWT_SECRET must be at least 32 bytes");
		return new SecretKeySpec(bytes, "HmacSHA256");
	}

	@Bean
	JwtEncoder jwtEncoder(SecretKey jwtKey) {
		return new NimbusJwtEncoder(new ImmutableSecret<>(jwtKey.getEncoded()));
	}

	@Bean
	JwtDecoder jwtDecoder(SecretKey jwtKey) {
		return NimbusJwtDecoder.withSecretKey(jwtKey).macAlgorithm(MacAlgorithm.HS256).build();
	}

	@Bean
	PasswordEncoder passwordEncoder() {
		return new BCryptPasswordEncoder();
	}

	@Bean
	SecurityFilterChain security(HttpSecurity http) throws Exception {
		JwtGrantedAuthoritiesConverter claims = new JwtGrantedAuthoritiesConverter();
		claims.setAuthoritiesClaimName("role");
		claims.setAuthorityPrefix("ROLE_");
		JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
		converter.setJwtGrantedAuthoritiesConverter(claims);
		return http.csrf(csrf -> csrf.disable())
				.sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.authorizeHttpRequests(a -> a
						.requestMatchers("/api/restaurants/orders").authenticated()
						.requestMatchers(HttpMethod.GET, "/api/restaurants/**")
						.permitAll()
						.requestMatchers("/", "/index.html", "/app.js", "/app.css", "/favicon.ico", "/api/auth/**",
								"/api/payments/webhook", "/api/eval/actors", "/docs", "/docs/**", "/swagger-ui/**",
								"/v3/api-docs/**", "/actuator/health", "/actuator/info")
						.permitAll().anyRequest().authenticated())
				.oauth2ResourceServer(o -> o.jwt(j -> j.jwtAuthenticationConverter(converter))).build();
	}

	@org.springframework.stereotype.Service
	public static class Tokens {
		private final JwtEncoder encoder;

		public Tokens(JwtEncoder encoder) {
			this.encoder = encoder;
		}

		public String issue(User user) {
			Instant now = Instant.now();
			JwtClaimsSet claims = JwtClaimsSet.builder().issuer("tomato-live").issuedAt(now)
					.expiresAt(now.plus(12, ChronoUnit.HOURS)).subject(user.getId().toString())
					.claim("role", user.getRole().name()).build();
			return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
					.getTokenValue();
		}

		public static Long userId(org.springframework.security.oauth2.jwt.Jwt jwt) {
			return Long.valueOf(jwt.getSubject());
		}
	}
}