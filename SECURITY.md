# Security Guide

## Table of contents

- [Overview](#overview)
- [Authentication architecture](#authentication-architecture)
- [Authorization and RBAC](#authorization-and-rbac)
- [Password security](#password-security)
- [Payment webhook security](#payment-webhook-security)
- [Payment idempotency and integrity checks](#payment-idempotency-and-integrity-checks)
- [Demo payment endpoint protections](#demo-payment-endpoint-protections)
- [Frontend safety controls](#frontend-safety-controls)
- [Error handling and information exposure](#error-handling-and-information-exposure)
- [Secrets management](#secrets-management)
- [Current limitations and production hardening recommendations](#current-limitations-and-production-hardening-recommendations)

## Overview

This document covers implemented security controls in Tomato Live and practical hardening steps for production use.

Scope is based on actual code in:

- `src/main/java/com/tomato/tomato_live/security/SecurityConfig.java`
- `src/main/java/com/tomato/tomato_live/payment/PaymentWorkflow.java`
- `src/main/java/com/tomato/tomato_live/controller/WorkflowController.java`
- `src/main/java/com/tomato/tomato_live/service/Core.java`
- `src/main/java/com/tomato/tomato_live/exception/ApiErrors.java`
- `src/main/resources/static/app.js`
- `src/test/java/com/tomato/tomato_live/FrontendSecurityTest.java`

## Authentication architecture

JWT authentication is implemented with Spring Security OAuth2 resource server:

- Token signing algorithm: `HS256`
- Secret source: `app.jwt-secret` (`JWT_SECRET`)
- Token lifetime: 12 hours
- Claims:
  - `sub`: user ID
  - `role`: role name (`CUSTOMER`, `RESTAURANT`, `RIDER`, `ADMIN`)

Security constraints:

- Startup fails if `JWT_SECRET` is shorter than 32 bytes.
- Auth is stateless (`SessionCreationPolicy.STATELESS`).

## Authorization and RBAC

Role and access checks are layered:

1. HTTP-level rules in `SecurityConfig`.
2. Method-level rules via `@PreAuthorize`.
3. Service-level ownership checks (defense in depth).

Examples:

- `/api/orders` create/list requires `CUSTOMER`.
- `/api/restaurants/orders` requires authenticated restaurant access.
- `/api/riders/{id}/...` requires `RIDER` and rider-id ownership.
- `/api/admin/users` requires `ADMIN`.

Resource ownership enforcement is done in service logic, not only in controllers.

## Password security

- Passwords are hashed with `BCryptPasswordEncoder`.
- Authentication verifies hashes with `PasswordEncoder.matches`.
- Plain-text passwords are never persisted.

Validation boundaries:

- `Register.password` enforces minimum length 4.
- `ADMIN_PASSWORD` bootstrap also enforces minimum length 4.

## Payment webhook security

`POST /api/payments/webhook` is intentionally public (no JWT) and protected by HMAC signature verification:

- Header format: `X-Signature: t=<unix_seconds>,v1=<64-hex-hmac>`
- Signature input: exact raw bytes of `"<timestamp>." + body`
- Algorithm: `HmacSHA256`
- Constant-time comparison: `MessageDigest.isEqual`
- Timestamp tolerance: 300 seconds

Rejected cases include:

- missing/invalid signature format
- expired/future timestamps outside tolerance
- tampered payload bytes

## Payment idempotency and integrity checks

Payment workflow applies multiple integrity guards:

- Supported event types only:
  - `payment.succeeded`
  - `payment.failed`
- Event ID (`payment_events.event_id`) is used for idempotency.
- Reusing an existing event ID with different content is rejected.
- Successful payment amount must match order total exactly (`compareTo`).
- Conflicting final payment states are rejected.
- Successful payment can move order from `PLACED` to `ACCEPTED` only when eligible.

## Demo payment endpoint protections

`POST /api/payments/demo` is not open by default.

Controls:

- Feature flag required: `app.payment-demo-enabled=true` (`PAYMENT_DEMO_ENABLED=true`).
- Allowed roles only: `CUSTOMER` or `ADMIN`.
- Customer order-ownership is validated before simulation.
- Simulation uses server-side signing; `WEBHOOK_SECRET` is never exposed to browser code.

## Frontend safety controls

Frontend (`src/main/resources/static/app.js`) uses safer DOM APIs:

- `textContent`
- `createElement`
- `replaceChildren`

Guardrails:

- no `innerHTML`
- no `eval(...)`
- no `javascript:` URL construction

These constraints are enforced by `FrontendSecurityTest`.

## Error handling and information exposure

`ApiErrors` returns normalized error payloads:

```json
{
  "code": "REQUEST_REJECTED",
  "message": "...",
  "timestamp": "..."
}
```

Default server setting:

- `server.error.include-message=never`

This reduces accidental leakage of internal exception details in generic error responses.

## Secrets management

Secret inputs come from environment/configuration:

- `JWT_SECRET`
- `WEBHOOK_SECRET`
- `DB_PASSWORD`
- `MYSQL_ROOT_PASSWORD`
- optional `ADMIN_PASSWORD`

Current implementation notes:

- `EVAL_TOKEN` may exist in local env templates but is not currently used by endpoint authorization logic.

Recommended practices:

- never commit `.env` to source control
- rotate secrets periodically
- use platform secret managers in cloud environments
- keep dev/test secrets different from production

## Current limitations and production hardening recommendations

Implemented controls are suitable for demo/interview scope, but production hardening should include:

- HTTPS-only deployment with HSTS at the edge
- JWT key rotation strategy (current setup uses a single symmetric key)
- rate limiting and abuse controls on auth/webhook endpoints
- stronger password policy (length/complexity) and account lockout strategy
- audit logging for sensitive actions
- centralized secret manager with rotation automation
- optional webhook replay-window storage keyed by timestamp+signature if provider model requires it

These recommendations are future improvements and are not claimed as already implemented.