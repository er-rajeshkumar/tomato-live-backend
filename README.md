# Tomato Live

Tomato Live is a Spring Boot backend for a food-delivery workflow with four roles: `CUSTOMER`, `RESTAURANT`, `RIDER`, and `ADMIN`.

It includes:

- JWT auth and role-based API access.
- Order creation with idempotency key + request fingerprint.
- Payment webhook verification with HMAC SHA-256.
- Rider dispatch using Redis GEO proximity search.
- Live order tracking using SSE (`text/event-stream`).
- A static operations UI at `/`.

## Runtime stack

- Java 21 (`pom.xml` enforcer)
- Spring Boot 3.5.7
- MySQL + Flyway migrations
- Redis 7 (GEO index for riders)
- Springdoc OpenAPI (`/docs`)

## Quick start (Windows PowerShell)

```powershell
Set-Location D:\Learning\Tomato\tomato-live\tomato-live
Copy-Item .env.example .env
docker compose --env-file .env up -d mysql redis
.\mvnw.cmd spring-boot:run
```

Open:

- `http://localhost:8080/` (frontend)
- `http://localhost:8080/docs` (Swagger UI)
- `http://localhost:8080/actuator/health`

## Core flow

1. Customer creates order (`POST /api/orders`) with `Idempotency-Key`.
2. Payment webhook updates payment state (`POST /api/payments/webhook`).
3. On payment success, order moves `PLACED -> ACCEPTED`.
4. Restaurant moves `ACCEPTED -> READY`.
5. Dispatch offers order to nearby eligible riders.
6. Rider accepts offer and updates location.
7. Tracking stream emits `status`, `offer`, `assignment`, `location`, `eta` events.

## Environment variables

Configured via `application.properties`, `.env.example`, and `compose.yaml`.

Required in normal runs:

- `DB_PASSWORD`
- `JWT_SECRET` (minimum 32 bytes)
- `WEBHOOK_SECRET`

Common optional toggles:

- `EVAL_ENABLED` (enables `POST /api/eval/actors`)
- `PAYMENT_DEMO_ENABLED` (enables `POST /api/payments/demo`)
- `DEMO_SEED_ENABLED` (enables demo seeding)
- `RIDER_CAPACITY` (default rider capacity at registration)

Notes from current config:

- App code reads Redis settings from `REDIS_HOST` and `REDIS_PORT`.
- `SPRING_DATA_REDIS_HOST` and `SPRING_DATA_REDIS_PORT` in local `.env` are not used by current `application.properties`.
- In `compose.yaml`, the `app` service currently passes `EVAL_ENABLED` and `RIDER_CAPACITY`, but does not pass `DEMO_SEED_ENABLED` or `PAYMENT_DEMO_ENABLED`.

## API groups

- Auth: `/api/auth/*`
- Restaurants/menu: `/api/restaurants*`
- Orders/tracking: `/api/orders*`
- Riders/offers: `/api/riders/{id}/*`
- Payments: `/api/payments/*`
- Support: `/api/support/ask`
- Eval: `/api/eval/actors`
- Admin: `/api/admin/users`

See `API_DOCUMENTATION.md` for endpoint contracts.

## Testing

```powershell
.\mvnw.cmd -Punit-tests test
.\mvnw.cmd -Pintegration-tests test
```

Integration tests use Testcontainers (`mysql:8.4`, `redis:7-alpine`) and are marked `@Testcontainers(disabledWithoutDocker = true)`.

## Docs map

- `ARCHITECTURE.md`
- `API_DOCUMENTATION.md`
- `DATABASE.md`
- `SETUP_AND_DEPLOYMENT.md`
- `TESTING.md`
- `SECURITY.md`
- `DEMO_GUIDE.md`