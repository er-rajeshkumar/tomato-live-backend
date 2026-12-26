# Architecture

## Overview

Tomato Live is a modular monolith built as one Spring Boot app.

```mermaid
flowchart LR
  Client[Browser or API Client] --> Security[Spring Security]
  Security --> Controller[Controllers]
  Controller --> Service[Business Services]
  Service --> MySQL[(MySQL)]
  Service --> Redis[(Redis GEO)]
  Service --> SSE[SSE Emitters]
  Webhook[Payment Sender] --> Controller
```

## Main modules

- `controller/*`: HTTP routing, request binding, JWT principal extraction.
- `service/Core`: registration/login, menu management, order create/read.
- `service/Lifecycle`: status transition rules and history updates.
- `payment/PaymentWorkflow`: webhook signature verification + payment apply logic.
- `dispatch/Dispatch`: offer generation worker + offer acceptance.
- `tracking/RiderTracker`: rider ping persistence + Redis GEO updates.
- `service/Tracking`: SSE subscription and event publish.
- `tracking/EtaEstimator`: pickup ETA estimation.
- `support/SupportService`: grounded support answers.

## Order lifecycle

```mermaid
stateDiagram-v2
  [*] --> PLACED
  PLACED --> ACCEPTED: payment.succeeded webhook
  PLACED --> CANCELLED: customer
  ACCEPTED --> READY: restaurant
  READY --> PICKED_UP: assigned rider
  PICKED_UP --> DELIVERED: assigned rider
```

Important implementation rules:

- `PLACED -> ACCEPTED` is only through `PaymentWorkflow.paymentAccepted`.
- `READY -> PICKED_UP` requires an assigned rider (`deliveries` record with rider id).
- On `DELIVERED`, rider `active_deliveries` is decremented under lock.

## Dispatch flow

- `Dispatch.Worker.poll()` runs every 2 seconds.
- Expired pending offers are marked `EXPIRED`.
- Dispatchable `READY` orders are scanned and passed to `offerNext`.
- Rider candidates come from Redis GEO radius search (20 km, nearest first, limit 500).
- Candidate rider must also pass MySQL checks (`AVAILABLE`, fresh `lastSeen`, capacity not full).
- Offer expiration window is 30 seconds.

## Tracking flow

- `GET /api/orders/{id}/track` registers an in-memory `SseEmitter`.
- First payloads: `status` and `eta` snapshot.
- Later events: `status`, `offer`, `assignment`, `location`, `eta`.
- Publishing is usually deferred until transaction commit via `afterCommit`.

## Consistency and concurrency

- Order/rider critical updates use pessimistic locking (`orders.lock`, `riders.lock`).
- Delivery uniqueness is enforced by DB unique constraint on `deliveries.order_id`.
- Order create idempotency is enforced by `(customer_id, idempotency_key)` + `request_hash`.
- Payment event idempotency is enforced by `payment_events.event_id`.

## Security boundaries

- JWT bearer auth is stateless and uses HS256.
- Method-level role checks use `@PreAuthorize`.
- Services enforce ownership checks in addition to controller/method checks.
- Payment webhook endpoint is public but requires valid `X-Signature` and timestamp window.

## Known limits in current implementation

- SSE subscriber registry is in-process memory.
- ETA is pickup-oriented (rider-to-restaurant); customer destination is not stored.
- Dispatch is polling-based, not queue/event-bus based.