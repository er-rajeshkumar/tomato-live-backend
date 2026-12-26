# Tomato Live

Java 21 / Spring Boot 3.5 modular-monolith food-delivery backend. MySQL is the source of truth; Redis GEO accelerates nearby-rider discovery. See [ARCHITECTURE.md](ARCHITECTURE.md) for transactions, state transitions and operational limits.

## Requirements

- JDK 21, Maven wrapper, MySQL 8+, Redis 7+; Docker/Compose optional for local services.
- Set `JAVA_HOME` to a JDK, not a JRE. Windows: `mvnw.cmd clean test`; Unix: `./mvnw clean test`.
- Optional preflight check (Windows PowerShell): `./scripts/check-env.ps1`.
- Maven now enforces Java 21+ early with a clear error if an older runtime is used.

## Configuration and launch

1. Copy `.env.example` to `.env`; **replace** all placeholder passwords/secrets with independently generated, strong values. Do not commit `.env`. The published development webhook test secret `whsec_aiopen_r2_test` can be used *only* for local testing, via `WEBHOOK_SECRET`.
2. `docker compose --env-file .env up --build` starts MySQL (host port 3307), Redis (6379) and the application (8080). MySQL and Redis have health checks. If running the app on the host instead, start dependencies with `docker compose --env-file .env up -d mysql redis`, export `DB_URL`, `DB_USER`, `DB_PASSWORD`, `REDIS_HOST`, `JWT_SECRET`, `WEBHOOK_SECRET`, and run `mvnw.cmd spring-boot:run`.
3. Flyway applies `V1`–`V3` on a new database; JPA schema validation prevents accidental schema drift. Do not use Hibernate `ddl-auto=update` in deployed environments.
4. Swagger UI: `http://localhost:8080/docs` (`/v3/api-docs` for the raw OpenAPI document); health: `/actuator/health`.
5. A built-in operations frontend is served at `http://localhost:8080/` (static files under `src/main/resources/static/`). It supports register/login, order creation, a restaurant-menu browser with one-click order builder, rider location/offer acceptance, SSE tracking, webhook simulation, and evaluation actor provisioning.

Required env: `DB_PASSWORD`, `JWT_SECRET` (at least 32 bytes), `WEBHOOK_SECRET`. `DB_URL`, `DB_USER`, `REDIS_HOST`, `REDIS_PORT`, `RIDER_CAPACITY` are configurable. Optional `ADMIN_EMAIL`/`ADMIN_PASSWORD` bootstrap an administrator on first startup. `EVAL_ENABLED` defaults to `false`. `PAYMENT_DEMO_ENABLED` defaults to `false`; set it to `true` only for local demo/testing when you need `POST /api/payments/demo`.

## API walk-through

Register customer/restaurant/rider with `POST /api/auth/register` (`email`, `password`, `role`; restaurants also require `name`, `lat`, `lng`). `POST /api/auth/login` issues a signed JWT. Use `Authorization: Bearer <token>` on protected calls. Restaurant creates catalog entries with `POST /api/restaurants/menu` (`name`, `price`). `GET /api/restaurants/{id}/menu` lists them.

Customer submits `POST /api/orders` with `Idempotency-Key` and JSON `{ "restaurantId": 1, "items": [{ "menuItemId": 1, "quantity": 2 }] }`. The server uses stored menu prices and returns `PLACED`. A matching retry returns the original order; a conflicting payload returns 409. Customer lists orders with `GET /api/orders`, restaurant lists incoming orders with `GET /api/restaurants/orders` (first 50). `GET /api/orders/{id}` enforces ownership. `POST /api/orders/{id}/status` accepts `{ "status": "READY" }` etc. Only the signed payment webhook can move PLACED to ACCEPTED; restaurant moves ACCEPTED to READY; assigned rider moves READY to PICKED_UP and PICKED_UP to DELIVERED; customer may cancel only unpaid PLACED orders.

For `POST /api/payments/webhook`, send raw JSON `{ "id": "evt-1", "type": "payment.succeeded", "data": { "order_id": 1, "amount": 10.00 } }`. The header is `X-Signature: t=<unix_seconds>,v1=<lowercase hex HMAC_SHA256(WEBHOOK_SECRET, "<t>." + raw body)>`. Timestamp tolerance is 300 seconds; event IDs are persisted for deduplication; duplicate IDs with conflicting contents are rejected. Never reserialize the JSON before computing its signature. An external payment gateway integration/checkout is **not** included: the webhook represents a verified payment-provider event, not an instruction to charge a card. `POST /api/payments/demo` is disabled by default and returns 403 unless `PAYMENT_DEMO_ENABLED=true`.

Rider pings `POST /api/riders/{id}/location` (`lat`, `lng`). Dispatch starts only when an order is `READY`; a background worker finds the nearest eligible rider within 20 km, creates a 30-second offer, expires stale offers, then tries another rider. Fetch offers with `GET /api/riders/{id}/offers` (`offers[].offer_id`, `offers[].order_id`) and accept with `POST /api/riders/{id}/offers/{offerId}/accept`. For SSE use `GET /api/orders/{id}/track` with Bearer authentication; event names are `status`, `offer`, `assignment`, `location`, `eta`. ETA is intentionally conservative: pickup ETA is estimated from rider-to-restaurant distance when possible, otherwise the API emits an explicit reason why ETA is unavailable. `POST /api/support/ask` takes `question` and optional `orderId` (otherwise the latest owned order) and returns grounded fields: `answer`, `delay_category`, `order_status`, `payment_status`, `eta`.

Evaluation `POST /api/eval/actors` is disabled unless `EVAL_ENABLED=true`. No extra evaluator header is required. Example request: `{ "riders": 10, "restaurants": 5, "customers": 10, "near": { "lat": 28.6139, "lng": 77.209 }, "rider_capacity": 2 }`. It returns rider actors with `id`, `token`, `capacity`, and restaurant/customer actors with `id`, `token`; it also seeds restaurant menus and rider locations. Never enable this endpoint on a public production deployment.

## Tests and deployment

`mvnw.cmd clean test` runs JUnit/Mockito unit tests and MySQL/Redis Testcontainers integration tests when a Docker daemon is available. Tests include raw-signature validation, order calculation, state guards, expiry, capacity, replay, JWT API access, SSE subscription and simultaneous acceptance. To run the **opt-in functional simulation**, set `RUN_SIMULATION=true` and run `mvnw.cmd -Dtest=ApiIntegrationTest#simulateTwoHundredOrdersAndOneHundredRiders test` (requires Docker). The simulation creates 200 orders/100 riders, but is not a throughput benchmark. `mvnw.cmd clean package` produces the jar. Container deployment uses a non-root JRE runtime; provide real environment secrets through your platform secret store rather than image layers.

CI (`.github/workflows/ci.yml`) runs the unit-test profile on Temurin JDK 21 for each push and pull request.

For repeatable local runs, two test profiles are available:

- `mvnw.cmd -Punit-tests test` runs all tests except `*IntegrationTest`.
- `mvnw.cmd -Pintegration-tests test` runs only `*IntegrationTest` classes.

If Testcontainers reports "Could not find a valid Docker environment" on Windows while `docker info` works, check `%USERPROFILE%\\.testcontainers.properties` and remove stale forced strategies. A safe baseline is:

`docker.client.strategy=org.testcontainers.dockerclient.EnvironmentAndSystemPropertyClientProviderStrategy`

Then re-open the terminal, ensure Docker Desktop is running, and rerun tests. Integration tests are annotated with `@Testcontainers(disabledWithoutDocker = true)`, so they are skipped instead of failing hard when Docker is unavailable.

On Windows Docker Desktop, if needed, force the Linux engine pipe before integration tests:

`$env:DOCKER_HOST = "npipe:////./pipe/dockerDesktopLinuxEngine"`

**Known gaps (do not describe these as production-ready):** SSE subscriptions live only in one JVM; dispatch uses database polling rather than a message broker, the first 100 oldest unassigned orders may starve newer orders if none can find a rider, no geospatial search beyond 20 km, no payment-provider checkout/refunds, no measured 50,000-orders/day benchmark, and no distributed rate limiting or dead-letter queue. ETA currently covers rider-to-restaurant pickup only and does not include destination-route travel because customer destination routing is not modeled yet. The functional simulation does not establish a performance SLA. These require additional work before multi-instance production operation. Protect and rotate any password that appeared in earlier Git commits before publishing this repository.