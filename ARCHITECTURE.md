# Tomato Live architecture

## Modules and data flow

```text
JWT client -> Spring Security -> controllers/DTO validation -> services -> JPA -> MySQL
                                                  |-> Redis GEO (rider proximity)
Payment provider -> raw-body HMAC verifier -> locked payment/order transaction -> dispatch poll
SSE clients <- per-order emitter registry <- after-commit notifications
```

Single Spring Boot process; `entity/Domain.java` groups domain tables, `Store.java` groups repositories, controllers expose DTOs, services own business rules. These nested classes are a compact initial modular-monolith layout, not separate deployables. MySQL/Flyway owns all durable data. Redis holds only an expendable location-search index. Spring Security checks JWT and roles; services additionally check actor ownership. BCrypt hashes passwords. JWT signing key, webhook secret and database passwords come from environment variables.

## Relational model

`users` (unique email, role, BCrypt hash) link one-to-one via `user_id` to `customers`, `restaurants`, or `riders`. Restaurant `menu_items` store unit prices. `orders` point to customer and restaurant; `order_items` snapshot menu prices and quantities. A unique `(customer_id,idempotency_key)` prevents duplicate creates; `request_hash` rejects reuse with different input. `payments` are unique per order; `payment_events` are unique by provider event ID. `order_status_history` audits state changes. `deliveries` have a unique `order_id` (at most one winner) and an optional rider reference. `delivery_offers` capture rider, state and expiry. `rider_locations` persist last known coordinates; riders also store last-seen and active-delivery count. Foreign keys, non-negative checks and dispatch-oriented indexes are defined in Flyway migrations. All these entities use explicit IDs to avoid eager loading/cycles.

## Lifecycle and payment

```text
PLACED --verified SUCCESS webhook--> ACCEPTED --restaurant--> READY
READY --assigned rider--> PICKED_UP --assigned rider--> DELIVERED
PLACED --customer--> CANCELLED (only before verified payment)
```

Order creation calculates totals from the **database** and inserts order, item snapshots, pending payment and history in one transaction. DB uniqueness is the final defense when requests with the same idempotency key race. Webhook signature is HMAC-SHA256 of `<timestamp>.<exact raw body bytes>`; it compares in constant time and rejects timestamps outside ±300 seconds. A transaction locks the order, reads its payment, checks/stores the unique event ID and only then marks a pending payment SUCCESS/FAILED; only verified SUCCESS permits ACCEPTED. Same-event redelivery is a no-op. No direct checkout integration or automatic refund is present.

## Dispatch/concurrency

A background scheduled worker scans committed, paid, unassigned orders. Per-order DB pessimistic lock serializes worker and acceptance operations. Redis GEO sorts nearby riders by distance to restaurant (20-km radius; maximum 500 results). Each eligible rider must be AVAILABLE, seen within 60 seconds and below capacity. An offer expires after 30 seconds; the next poll marks it EXPIRED and tries another rider. Rider ping updates MySQL and Redis GEO. A five-second sweeper marks riders OFFLINE after 60 seconds and removes their GEO entries. Eligibility always checks MySQL last-seen too, even if Redis contains stale data.

Acceptance locks **order then rider** in a transaction, checks offer expiry, verified payment and current capacity, increments `active_deliveries` and inserts a delivery (unique `order_id`). Two acceptances for one order serialize on the order; two orders sharing one rider serialize on the rider. Completion decrements capacity while holding the rider lock. Database check constraints offer a final capacity invariant. Transactions keep MySQL authoritative; Redis writes can get ahead of a rolled-back location transaction, so DB freshness/eligibility filters remain mandatory.

This worker is durable via persisted orders/offers, but it is **polling**, not a Redis message queue. Current oldest-first 100-item batches can starve newer orders if older ones have no eligible riders; production should add a leased, indexed dispatch job table/outbox with backoff and dead-letter monitoring. Such a change should retain order/rider row locks and idempotent handlers. No throughput guarantee has been benchmarked.

## Streaming, support and failure boundaries

`GET /api/orders/{id}/track` authenticates and checks ownership before adding a subscriber. An in-memory thread-safe emitter list per order supports multiple subscribers; status, assignment and assigned-rider location are published **after commit**. Disconnect/timeout removes emitters. The service also emits `eta` events: when rider and restaurant coordinates are available, it estimates pickup ETA from rider-to-restaurant distance with a fixed speed assumption; otherwise it emits an explicit reason that ETA is unavailable. Multiple application instances need Redis Pub/Sub or another shared event bus plus replayable event IDs; the current local SSE registry does not provide cross-instance delivery or reconnect replay.

Support `POST /api/support/ask` reuses authenticated customer ownership checks and reads actual order/payment/delivery rows. It identifies *observed* conditions only; no external LLM or fabricated ETA. Database, Redis or payment-provider outages must be monitored and retried with bounded policies before production. An invalid webhook is rejected; a valid duplicate event is idempotent. Only one JVM's scheduled worker is needed for performance, although DB locks protect basic correctness across instances. Add request rate limiting, distributed audit/observability, refunds, load tests, security reviews, and full lifecycle concurrency tests before using this for live payments.

## Design choices and interview topics

- **Why MySQL and Redis?** MySQL provides durable transactions/constraints; Redis GEO accelerates proximity search but cannot decide assignment.
- **Why pessimistic locks?** Straightforward serializable decisions at the order and rider level; trade-off is lock contention under heavy load. Optimistic versioned updates or conditional SQL updates are alternatives.
- **Why idempotency?** Networks retry requests; unique DB keys and payment event IDs make retry effects safe even under concurrent arrivals.
- **Why after-commit SSE?** A client must never observe a state change that later rolls back.
- **What is not proven?** 50,000 daily orders, multi-instance SSE, load behavior and end-to-end refund handling. An opt-in 200-order/100-rider functional simulation is available, but does not measure throughput.