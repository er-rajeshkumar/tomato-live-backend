# Demo Guide

## Table of contents

- [Purpose](#purpose)
- [Prerequisites](#prerequisites)
- [Start the system](#start-the-system)
- [Suggested demo sequence](#suggested-demo-sequence)
- [Role notes and constraints](#role-notes-and-constraints)
- [Useful URLs](#useful-urls)
- [Known limitations to mention during demo](#known-limitations-to-mention-during-demo)

## Purpose

This guide gives a repeatable, evaluator-friendly walkthrough of the implemented Tomato Live backend flow.

## Prerequisites

- Java 21+
- Docker Desktop (or equivalent Docker engine)
- MySQL and Redis (either local installs or via Docker Compose)
- `.env` created from `.env.example`

Optional toggles for demo:

- `PAYMENT_DEMO_ENABLED=true` to enable `POST /api/payments/demo`
- `EVAL_ENABLED=true` to enable `POST /api/eval/actors`

If you run the backend as the `app` container from `compose.yaml`, confirm `PAYMENT_DEMO_ENABLED` is also wired in `app.environment` (it is not present there by default).

## Start the system

### Windows PowerShell

```powershell
Set-Location D:\Learning\Tomato\tomato-live\tomato-live
Copy-Item .env.example .env -ErrorAction SilentlyContinue
docker compose --env-file .env up -d mysql redis
.\mvnw.cmd spring-boot:run
```

### Linux/macOS

```bash
cd /path/to/tomato-live
cp -n .env.example .env
docker compose --env-file .env up -d mysql redis
./mvnw spring-boot:run
```

## Suggested demo sequence

1. **Open frontend and verify health**
   - Navigate to `http://localhost:8080/`.
   - Click `Check API Health` and show `UP`.

2. **Register and login as customer**
   - Use the Authentication panel.
   - Show JWT-bearing session in the Session panel.

3. **Browse restaurants and create a customer order**
   - Load restaurants.
   - If needed, register/login as restaurant and add one menu item first.
   - As customer, create order with `Idempotency-Key`.

4. **Demonstrate payment flow**
   - If `PAYMENT_DEMO_ENABLED=true`, use `Demo Payment` with `SUCCESS`.
   - Explain that backend signs webhook internally (secret is not exposed to browser code).

5. **Login as restaurant and move order to READY**
   - Use restaurant workspace.
   - Show incoming orders and mark selected order as `READY`.

6. **Login as rider, update location, and accept offer**
   - Ping rider location.
   - Get offers and accept one.
   - Show assignment in rider/customer views.

7. **Demonstrate real-time tracking**
   - As customer, open `Live Tracking` for the order.
   - Show event stream updates (`status`, `offer`, `assignment`, `location`, `eta`).

8. **Complete delivery**
   - As rider, set status to `PICKED_UP`, then `DELIVERED`.
   - Show final order state.

9. **Demonstrate customer support endpoint**
   - As customer, call `POST /api/support/ask` from UI.
   - Show grounded response with delay category and ETA context.

10. **Show Swagger/OpenAPI docs**
    - Open `http://localhost:8080/docs`.
    - Highlight role-protected endpoints and webhook endpoint contract.

11. **Optional: Eval provisioning**
    - If `EVAL_ENABLED=true`, call `POST /api/eval/actors` from Dev Tools.
    - Mention this endpoint is intentionally disabled by default.

## Role notes and constraints

- Customer can cancel only while order is `PLACED`.
- `PLACED -> ACCEPTED` is payment-driven, not a manual status API call.
- Restaurant can move `ACCEPTED -> READY`.
- Assigned rider can move `READY -> PICKED_UP -> DELIVERED`.
- Rider offers expire after 30 seconds if not accepted.

## Useful URLs

- Frontend: `http://localhost:8080/`
- Swagger UI: `http://localhost:8080/docs`
- OpenAPI JSON: `http://localhost:8080/v3/api-docs`
- Health: `http://localhost:8080/actuator/health`

## Known limitations to mention during demo

- 50,000 orders/day is a design target; no committed load benchmark report is included.
- SSE fan-out is in-memory per app instance.
- ETA currently estimates rider-to-restaurant pickup timing; customer destination routing is not stored.