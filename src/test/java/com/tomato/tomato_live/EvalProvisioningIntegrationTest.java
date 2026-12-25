package com.tomato.tomato_live;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest(properties = "app.eval-enabled=true")
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class EvalProvisioningIntegrationTest {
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

	@Test
	void provisionsActorsWithRequiredContractWithoutEvalHeader() throws Exception {
		String request = """
				{"riders":2,"restaurants":1,"customers":1,"near":{"lat":28.6139,"lng":77.2090},"rider_capacity":2}
				""";
		mvc.perform(post("/api/eval/actors").contentType(MediaType.APPLICATION_JSON).content(request))
				.andExpect(status().isOk()).andExpect(jsonPath("$.riders[0].id").isNumber())
				.andExpect(jsonPath("$.riders[0].token").isString())
				.andExpect(jsonPath("$.riders[0].capacity").value(2))
				.andExpect(jsonPath("$.riders[0].riderCapacity").doesNotExist())
				.andExpect(jsonPath("$.restaurants[0].id").isNumber())
				.andExpect(jsonPath("$.restaurants[0].token").isString())
				.andExpect(jsonPath("$.restaurants[0].capacity").doesNotExist())
				.andExpect(jsonPath("$.customers[0].id").isNumber())
				.andExpect(jsonPath("$.customers[0].token").isString())
				.andExpect(jsonPath("$.customers[0].capacity").doesNotExist());
	}
}
