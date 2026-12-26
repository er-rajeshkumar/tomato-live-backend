# Setup and Deployment Guide

## Table of contents

- [Prerequisites](#prerequisites)
- [Environment configuration](#environment-configuration)
- [Windows local setup (PowerShell)](#windows-local-setup-powershell)
- [Linux/macOS local setup](#linuxmacos-local-setup)
- [Run with Docker Compose](#run-with-docker-compose)
- [Run tests](#run-tests)
- [Build the JAR](#build-the-jar)
- [Deployment options](#deployment-options)
- [Troubleshooting](#troubleshooting)

## Prerequisites

- JDK 21+
- Maven wrapper (`mvnw` / `mvnw.cmd`) from repository
- MySQL 8.4+ (or compose MySQL)
- Redis 7+ (or compose Redis)
- Docker Desktop + `docker compose` (required for integration tests)

## Environment configuration

1. Copy template:

```powershell
Copy-Item .env.example .env
```

2. Edit `.env` and set strong values for secrets:

- `DB_PASSWORD`
- `MYSQL_ROOT_PASSWORD` (for compose)
- `JWT_SECRET` (at least 32 bytes)
- `WEBHOOK_SECRET`

3. Optional toggles:

- `EVAL_ENABLED=true` to enable `/api/eval/actors`
- `PAYMENT_DEMO_ENABLED=true` to enable `/api/payments/demo`
- `DEMO_SEED_ENABLED=true` to seed demo actors/menu on empty DB

Current variable behavior to be aware of:

- Application code reads Redis from `REDIS_HOST` / `REDIS_PORT` (not `SPRING_DATA_REDIS_HOST` / `SPRING_DATA_REDIS_PORT`).
- `EVAL_TOKEN` exists in `.env` templates but is not currently consumed by backend code.

## Windows local setup (PowerShell)

### 1) Clone and enter project

```powershell
git clone https://github.com/er-rajeshkumar/tomato-live-backend.git
Set-Location .\tomato-live-backend
```

### 2) Optional environment pre-check

```powershell
.\scripts\check-env.ps1
```

### 3) Start MySQL and Redis only

```powershell
docker compose --env-file .env up -d mysql redis
```

This compose file maps MySQL to host port `3307`. If your `DB_URL` uses `3306`, use local MySQL instead of compose MySQL.

### 4) Start backend on host

```powershell
.\mvnw.cmd spring-boot:run
```

### 5) Open app tools

- Frontend: `http://localhost:8080/`
- Swagger UI: `http://localhost:8080/docs`
- Health: `http://localhost:8080/actuator/health`

## Linux/macOS local setup

```bash
git clone https://github.com/er-rajeshkumar/tomato-live-backend.git
cd tomato-live-backend
cp .env.example .env
docker compose --env-file .env up -d mysql redis
./mvnw spring-boot:run
```

## Run with Docker Compose

Starts app + MySQL + Redis together:

```powershell
docker compose --env-file .env up --build
```

Stop stack:

```powershell
docker compose --env-file .env down
```

## Run tests

### Unit tests only

```powershell
.\mvnw.cmd -Punit-tests test
```

### Integration tests only (Testcontainers)

```powershell
.\mvnw.cmd -Pintegration-tests test
```

Note: this profile sets `app.eval-enabled=false` via Surefire system properties so integration tests are deterministic even if local `.env` has `EVAL_ENABLED=true`.

### Full test run

```powershell
.\mvnw.cmd clean test
```

### Optional simulation-gated test

```powershell
$env:RUN_SIMULATION = "true"
.\mvnw.cmd -Dtest=ApiIntegrationTest#simulateTwoHundredOrdersAndOneHundredRiders test
```

## Build the JAR

```powershell
.\mvnw.cmd clean package
```

Expected artifact:

- `target/tomato-live-0.0.1-SNAPSHOT.jar`

Run JAR:

```powershell
java -jar .\target\tomato-live-0.0.1-SNAPSHOT.jar
```

## Deployment options

### Local JVM deployment

- Use host MySQL + Redis or compose dependencies.
- Set environment variables before `spring-boot:run` or `java -jar`.

### Docker Compose deployment

- Uses `compose.yaml` services: `mysql`, `redis`, `app`.
- `app` service receives env vars from `.env`.
- Includes service health checks and dependency startup ordering.
- Current compose `app` env wiring does not include `DEMO_SEED_ENABLED` or `PAYMENT_DEMO_ENABLED`; add them under `app.environment` if you need those flags in containerized app runs.

### Generic cloud/container deployment

- Build from `Dockerfile` (multi-stage, non-root runtime user).
- Inject secrets using platform secret manager.
- No provider-specific deployment descriptors are committed (for example Render/Aiven configs are not present).

## Troubleshooting

### JDK version error

Symptom: Maven enforcer fails for Java version.

Fix: install JDK 21+ and point `JAVA_HOME` to JDK.

### Missing Docker for integration tests

Symptom: Testcontainers cannot find valid Docker environment.

Checks:

```powershell
docker info
```

If needed, on Windows Docker Desktop set:

```powershell
$env:DOCKER_HOST = "npipe:////./pipe/dockerDesktopLinuxEngine"
```

### Testcontainers strategy issue

If `docker info` works but tests still cannot detect Docker, review `%USERPROFILE%\.testcontainers.properties` and remove stale forced strategies. A common baseline is:

```properties
docker.client.strategy=org.testcontainers.dockerclient.EnvironmentAndSystemPropertyClientProviderStrategy
```

### `401` on protected APIs

- Ensure `Authorization: Bearer <token>` is present.
- Re-login if token expired.
- Ensure role matches endpoint requirements.

### Payment demo endpoint returns `403`

- Set `PAYMENT_DEMO_ENABLED=true`.
- Use `CUSTOMER` or `ADMIN` token.
- Customer can only trigger demo for order they are authorized to view.

### Eval endpoint returns `404`

- Set `EVAL_ENABLED=true`.

### Flyway/JPA startup failure

- Verify DB schema and migration state.
- Keep `ddl-auto=validate`; do not rely on Hibernate auto-update in shared environments.
