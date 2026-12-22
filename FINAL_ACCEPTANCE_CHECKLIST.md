# Tomato Live Final Acceptance Checklist

This checklist maps the requested acceptance criteria to implemented code paths and known caveats.

## Mandatory endpoints

- `POST /api/orders`: implemented in `src/main/java/com/tomato/tomato_live/controller/CoreController.java` (`OrdersApi#create`) with idempotency + request-hash checks in `src/main/java/com/tomato/tomato_live/service/Core.java` (`OrdersService#create` and `retry`).
- `POST /api/orders/{id}/status`: implemented in `src/main/java/com/tomato/tomato_live/controller/CoreController.java` and guarded by transition rules in `src/main/java/com/tomato/tomato_live/service/Lifecycle.java`.
- `POST /api/riders/{id}/location`: implemented in `src/main/java/com/tomato/tomato_live/controller/WorkflowController.java` and `src/main/java/com/tomato/tomato_live/tracking/RiderTracker.java` with validation + offline sweeper.
- `POST /api/riders/{id}/offers/{offerId}/accept`: implemented in `src/main/java/com/tomato/tomato_live/controller/WorkflowController.java` and `src/main/java/com/tomato/tomato_live/dispatch/Dispatch.java` with order/rider locking.
- `GET /api/orders/{id}`: implemented in `src/main/java/com/tomato/tomato_live/controller/CoreController.java` and ownership checks in `src/main/java/com/tomato/tomato_live/service/Core.java`.
- `GET /api/orders/{id}/track` (SSE): implemented in `src/main/java/com/tomato/tomato_live/controller/CoreController.java` and `src/main/java/com/tomato/tomato_live/service/Tracking.java`.
- `POST /api/payments/webhook`: implemented in `src/main/java/com/tomato/tomato_live/controller/WorkflowController.java` and `src/main/java/com/tomato/tomato_live/payment/PaymentWorkflow.java`.
- `POST /api/eval/actors`: implemented in `src/main/java/com/tomato/tomato_live/controller/ExtrasController.java` and `src/main/java/com/tomato/tomato_live/config/Provisioning.java`.
- `GET /api/riders/{id}/offers`: implemented in `src/main/java/com/tomato/tomato_live/controller/WorkflowController.java` and `src/main/java/com/tomato/tomato_live/dispatch/Dispatch.java`.
- `POST /api/support/ask`: implemented in `src/main/java/com/tomato/tomato_live/controller/ExtrasController.java` and `src/main/java/com/tomato/tomato_live/support/SupportService.java`.

## Data, security, and persistence

- JWT auth + RBAC: `src/main/java/com/tomato/tomato_live/security/SecurityConfig.java`.
- Password hashing (BCrypt): `src/main/java/com/tomato/tomato_live/security/SecurityConfig.java`.
- MySQL schema + constraints + indexes: `src/main/resources/db/migration/V1__core.sql`, `V2__request_hash_type.sql`, `V3__payment_event_status.sql`.
- Global API errors: `src/main/java/com/tomato/tomato_live/exception/ApiErrors.java`.
- OpenAPI/Swagger at `/docs`: `src/main/java/com/tomato/tomato_live/config/OpenApiConfig.java` and `src/main/resources/application.properties`.

## Concurrency and idempotency controls

- Order creation idempotency key + request hash: `OrdersService#create` in `src/main/java/com/tomato/tomato_live/service/Core.java`.
- Payment webhook replay/idempotency by event ID: `PaymentWorkflow#apply` in `src/main/java/com/tomato/tomato_live/payment/PaymentWorkflow.java`.
- Assignment safety: order/rider pessimistic locks and delivery uniqueness in `src/main/java/com/tomato/tomato_live/dispatch/Dispatch.java`.
- Delivery uniqueness race mapped to conflict response: `Dispatch.Handler#accept` in `src/main/java/com/tomato/tomato_live/dispatch/Dispatch.java`.
- Offline rider behavior (60s): `RiderTracker#expire` in `src/main/java/com/tomato/tomato_live/tracking/RiderTracker.java`.

## Tests status

- Unit/business tests: `src/test/java/com/tomato/tomato_live/BusinessRulesTest.java`, `PaymentWorkflowTest.java`.
- Integration tests (Testcontainers): `src/test/java/com/tomato/tomato_live/ApiIntegrationTest.java`.
- Basic app smoke: `src/test/java/com/tomato/tomato_live/TomatoLiveApplicationTests.java`.

## Current residual gaps to close before production claims

- Integration tests may be skipped when Testcontainers cannot establish Docker pipe connectivity on the host.
- SSE is in-memory per JVM; no cross-instance event bus/replay yet.
- Dispatch is polling-based; no message broker / dead-letter pipeline.
- ETA remains conservative (pickup estimate only; no destination-route ETA).
- No benchmark proving 50k orders/day throughput in this repository.
