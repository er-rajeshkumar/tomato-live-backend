# Testing Guide

## Table of contents

- [Overview](#overview)
- [Test structure](#test-structure)
- [Unit test approach](#unit-test-approach)
- [Integration test approach](#integration-test-approach)
- [Testcontainers requirements](#testcontainers-requirements)
- [Run commands](#run-commands)
- [Simulation-gated test](#simulation-gated-test)
- [Evaluation-related test behavior](#evaluation-related-test-behavior)
- [Interpreting results](#interpreting-results)

## Overview

The project includes fast unit/service tests plus integration tests that boot Spring with MySQL and Redis containers.

- Frameworks: JUnit 5, Mockito, Spring Boot test, Testcontainers.
- Coverage themes: auth, idempotency, lifecycle transitions, webhook verification, dispatch races, SSE authorization, and support grounding.

## Test structure

Location: `src/test/java/com/tomato/tomato_live/`

Representative classes:

- `AuthAndPaymentDemoTest` - login normalization, validation boundaries, demo payment authorization and feature-flag behavior
- `BusinessRulesTest` - idempotency logic, transition guards, dispatch acceptance races and offer expiry behavior
- `PaymentWorkflowTest` - HMAC/timestamp checks, amount checks, replay/idempotency behavior, supported types
- `TrackingAndLocationTest` - rider location persistence, stale rider offline transition, SSE subscribe authorization
- `SupportServiceTest` - delay categorization and grounded support response behavior
- `FrontendSecurityTest` - verifies frontend avoids unsafe primitives (`innerHTML`, `eval`, `javascript:`)
- `ApiIntegrationTest` - full workflow integration with Testcontainers
- `EvalProvisioningIntegrationTest` - eval provisioning contract when eval is enabled

## Unit test approach

Unit tests rely heavily on mocked repositories/services to validate business invariants:

- order total computed from persisted menu prices
- idempotency conflict on mismatched payload reuse
- role and ownership enforcement paths
- transition invalidity handling
- payment and dispatch conflict handling
- support response grounded on existing data only

## Integration test approach

Integration tests (`*IntegrationTest`) run with:

- real Spring context
- containerized MySQL 8.4
- containerized Redis 7
- `MockMvc` for HTTP assertions

They validate end-to-end flows such as:

- public restaurant browsing + secure protected endpoints
- order -> payment webhook -> accepted -> ready -> offer -> assignment
- duplicate webhook handling
- concurrent rider assignment conflict behavior
- eval endpoint availability based on config

## Testcontainers requirements

Integration tests are annotated with:

- `@Testcontainers(disabledWithoutDocker = true)`

Implication:

- If Docker is unavailable, integration tests are skipped instead of hard-failing.

## Run commands

### Windows PowerShell

```powershell
.\mvnw.cmd -Punit-tests test
.\mvnw.cmd -Pintegration-tests test
.\mvnw.cmd clean test
```

### Linux/macOS

```bash
./mvnw -Punit-tests test
./mvnw -Pintegration-tests test
./mvnw clean test
```

## Simulation-gated test

`ApiIntegrationTest` includes a functional simulation method gated by `RUN_SIMULATION=true`:

- Method: `simulateTwoHundredOrdersAndOneHundredRiders`
- Scope: workflow stress scenario (200 orders / 100 riders)
- Purpose: functional confidence under larger scenario, not throughput benchmark

Run (Windows):

```powershell
$env:RUN_SIMULATION = "true"
.\mvnw.cmd -Dtest=ApiIntegrationTest#simulateTwoHundredOrdersAndOneHundredRiders test
```

Run (Linux/macOS):

```bash
RUN_SIMULATION=true ./mvnw -Dtest=ApiIntegrationTest#simulateTwoHundredOrdersAndOneHundredRiders test
```

## Evaluation-related test behavior

- Default integration profile sets system property `app.eval-enabled=false`.
- `EvalProvisioningIntegrationTest` explicitly enables eval with `@SpringBootTest(properties = "app.eval-enabled=true")`.
- Contract tests confirm no extra eval token header is required by controller contract.

## Interpreting results

- Unit test failures usually indicate business-rule regressions.
- Integration test failures often indicate:
  - Docker/Testcontainers setup issues
  - schema/config mismatches
  - API behavior changes across modules
- Skipped integration tests can be expected when Docker is not available.

Useful output locations:

- Surefire reports: `target/surefire-reports/`
- Dump streams for failed JVM runs: `target/surefire-reports/*.dumpstream`
