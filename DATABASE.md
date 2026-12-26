# Database Documentation

## Table of contents

- [Overview](#overview)
- [Migration history](#migration-history)
- [Entity and table mapping](#entity-and-table-mapping)
- [Tables](#tables)
- [Relationships](#relationships)
- [Indexes and constraints](#indexes-and-constraints)
- [ER diagram](#er-diagram)
- [Migration execution strategy](#migration-execution-strategy)

## Overview

Tomato Live uses MySQL as the authoritative datastore.

- Schema source: Flyway SQL migrations under `src/main/resources/db/migration`.
- JPA mode: `spring.jpa.hibernate.ddl-auto=validate` (schema is validated, not auto-created).
- Core goals: transactional consistency, ownership enforcement, replay-safe order/payment handling.

## Migration history

- `V1__core.sql`
  - Creates all initial tables, foreign keys, checks, and key indexes.
- `V2__request_hash_type.sql`
  - Changes `orders.request_hash` from fixed `CHAR(64)` to `VARCHAR(64)`.
- `V3__payment_event_status.sql`
  - Adds `payment_events.status`, backfills from `payments`, then enforces `NOT NULL`.

## Entity and table mapping

| Java entity | Table |
| --- | --- |
| `Domain.User` | `users` |
| `Domain.Customer` | `customers` |
| `Domain.Restaurant` | `restaurants` |
| `Domain.MenuItem` | `menu_items` |
| `Domain.Rider` | `riders` |
| `Domain.RiderLocation` | `rider_locations` |
| `Order` | `orders` |
| `Domain.OrderItem` | `order_items` |
| `Domain.History` | `order_status_history` |
| `Domain.Payment` | `payments` |
| `Domain.PaymentEvent` | `payment_events` |
| `Domain.Delivery` | `deliveries` |
| `Domain.DeliveryOffer` | `delivery_offers` |

## Tables

### `users`

- PK: `id`
- Columns:
  - `email` unique, not null
  - `password_hash` not null
  - `role` not null (`CUSTOMER`, `RESTAURANT`, `RIDER`, `ADMIN`)
  - `created_at` not null

### `customers`

- PK: `id`
- FK: `user_id -> users.id`
- Unique: `user_id`

### `restaurants`

- PK: `id`
- FK: `user_id -> users.id`
- Unique: `user_id`
- Columns: `name`, `lat`, `lng`

### `menu_items`

- PK: `id`
- FK: `restaurant_id -> restaurants.id`
- Columns: `name`, `price`, `active`
- Check: `price >= 0`

### `riders`

- PK: `id`
- FK: `user_id -> users.id`
- Unique: `user_id`
- Columns: `status`, `capacity`, `active_deliveries`, `last_seen`
- Checks:
  - `capacity > 0`
  - `active_deliveries >= 0`
  - `active_deliveries <= capacity`

### `rider_locations`

- PK: `rider_id` (also FK to `riders.id`)
- Columns: `lat`, `lng`, `updated_at`
- Checks:
  - `lat BETWEEN -90 AND 90`
  - `lng BETWEEN -180 AND 180`

### `orders`

- PK: `order_id`
- FK:
  - `customer_id -> customers.id`
  - `restaurant_id -> restaurants.id`
- Columns: `status`, `total_amount`, `created_at`, `idempotency_key`, `request_hash`
- Unique key: `(customer_id, idempotency_key)`
- Check: `total_amount >= 0`

### `order_items`

- PK: `id`
- FK:
  - `order_id -> orders.order_id`
  - `menu_item_id -> menu_items.id`
- Columns: `quantity`, `unit_price`
- Checks:
  - `quantity > 0`
  - `unit_price >= 0`

### `order_status_history`

- PK: `id`
- FK: `order_id -> orders.order_id`
- Columns: `status`, `changed_at`

### `payments`

- PK: `id`
- FK: `order_id -> orders.order_id`
- Unique: `order_id` (one payment record per order)
- Column: `status` (`PENDING`, `SUCCESS`, `FAILED`, `REFUNDED` enum in code)

### `payment_events`

- PK: `event_id`
- FK: `order_id -> orders.order_id`
- Columns: `status`, `received_at`
- Purpose: webhook replay/idempotency and event audit

### `deliveries`

- PK: `id`
- FK:
  - `order_id -> orders.order_id`
  - `rider_id -> riders.id` (nullable)
- Unique: `order_id` (at most one delivery record per order)
- Columns: `assigned_at`, `completed_at`

### `delivery_offers`

- PK: `id`
- FK:
  - `order_id -> orders.order_id`
  - `rider_id -> riders.id`
- Columns: `status`, `expires_at`, `created_at`
- Purpose: persistent offer lifecycle (`PENDING`, `ACCEPTED`, `EXPIRED`, `REJECTED`)

## Relationships

- `users` is the identity root for all actor roles.
- `customers`, `restaurants`, and `riders` are one-to-one role extensions by `user_id`.
- `orders` belongs to one customer and one restaurant.
- `order_items` snapshots selected menu items and prices for each order.
- `payments` is one-to-one with order.
- `payment_events` is one-to-many from order (multiple webhook events over time).
- `deliveries` is zero-or-one per order.
- `delivery_offers` is one-to-many from order and from rider.
- `rider_locations` is one-to-one by rider.

## Indexes and constraints

Created in migrations:

- `idx_orders_restaurant (restaurant_id, created_at)`
- `idx_orders_customer (customer_id, created_at)`
- `idx_deliveries_rider (rider_id, completed_at)`
- `idx_offers_order (order_id, status)`
- `idx_offers_rider (rider_id, status, expires_at)`
- `uq_customer_request (customer_id, idempotency_key)` on `orders`
- Unique `payments.order_id`
- Unique `deliveries.order_id`

These support:

- fast owner dashboards (`orders` by customer/restaurant)
- dispatch filtering and offer lookup
- idempotent order creation and assignment race protection

## ER diagram

```mermaid
erDiagram
    users ||--o| customers : has
    users ||--o| restaurants : has
    users ||--o| riders : has

    restaurants ||--o{ menu_items : owns
    customers ||--o{ orders : places
    restaurants ||--o{ orders : receives

    orders ||--o{ order_items : contains
    menu_items ||--o{ order_items : references

    orders ||--|| payments : has
    orders ||--o{ payment_events : records

    riders ||--|| rider_locations : latest_location

    orders ||--o| deliveries : assigned_delivery
    riders ||--o{ deliveries : fulfills

    orders ||--o{ delivery_offers : offers
    riders ||--o{ delivery_offers : receives

    orders ||--o{ order_status_history : status_changes
```

## Migration execution strategy

- Flyway runs on application startup (`spring.flyway.enabled=true`).
- Migrations are applied in version order (`V1`, `V2`, `V3`).
- JPA validates schema against entities; startup fails if mismatched.
- Recommended rule: only Flyway should mutate schema in shared environments.
