# Tomato Live Tables

This document lists the core MySQL tables used by Tomato Live, along with creation SQL and minimal demo inserts.

## Notes

- Migrations are versioned in `src/main/resources/db/migration`.
- Runtime safety net: `spring.jpa.hibernate.ddl-auto=update` is enabled so missing tables/columns can be created from entities in development.
- Primary schema source for production should remain Flyway migrations.

---

## 1) `users`

```sql
CREATE TABLE users (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  email VARCHAR(190) NOT NULL UNIQUE,
  password_hash VARCHAR(255) NOT NULL,
  role VARCHAR(30) NOT NULL,
  created_at DATETIME(6) NOT NULL
);
```

## 2) `customers`

```sql
CREATE TABLE customers (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL UNIQUE,
  FOREIGN KEY (user_id) REFERENCES users(id)
);
```

## 3) `restaurants`

```sql
CREATE TABLE restaurants (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL UNIQUE,
  name VARCHAR(255) NOT NULL,
  lat DOUBLE NOT NULL,
  lng DOUBLE NOT NULL,
  FOREIGN KEY (user_id) REFERENCES users(id)
);
```

## 4) `menu_items`

```sql
CREATE TABLE menu_items (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  restaurant_id BIGINT NOT NULL,
  name VARCHAR(255) NOT NULL,
  price DECIMAL(12,2) NOT NULL,
  active BOOLEAN NOT NULL DEFAULT TRUE,
  FOREIGN KEY (restaurant_id) REFERENCES restaurants(id),
  CHECK (price >= 0)
);
```

## 5) `riders`

```sql
CREATE TABLE riders (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL UNIQUE,
  status VARCHAR(30) NOT NULL,
  capacity INT NOT NULL,
  active_deliveries INT NOT NULL DEFAULT 0,
  last_seen DATETIME(6),
  FOREIGN KEY (user_id) REFERENCES users(id),
  CHECK (capacity > 0),
  CHECK (active_deliveries >= 0),
  CHECK (active_deliveries <= capacity)
);
```

## 6) `rider_locations`

```sql
CREATE TABLE rider_locations (
  rider_id BIGINT PRIMARY KEY,
  lat DOUBLE NOT NULL,
  lng DOUBLE NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  FOREIGN KEY (rider_id) REFERENCES riders(id),
  CHECK (lat BETWEEN -90 AND 90),
  CHECK (lng BETWEEN -180 AND 180)
);
```

## 7) `orders`

```sql
CREATE TABLE orders (
  order_id BIGINT AUTO_INCREMENT PRIMARY KEY,
  customer_id BIGINT NOT NULL,
  restaurant_id BIGINT NOT NULL,
  status VARCHAR(30) NOT NULL,
  total_amount DECIMAL(12,2) NOT NULL,
  created_at DATETIME(6) NOT NULL,
  idempotency_key VARCHAR(128) NOT NULL,
  request_hash VARCHAR(64) NOT NULL,
  UNIQUE KEY uq_customer_request (customer_id, idempotency_key),
  FOREIGN KEY (customer_id) REFERENCES customers(id),
  FOREIGN KEY (restaurant_id) REFERENCES restaurants(id),
  CHECK (total_amount >= 0)
);

CREATE INDEX idx_orders_restaurant ON orders(restaurant_id, created_at);
CREATE INDEX idx_orders_customer ON orders(customer_id, created_at);
```

## 8) `order_items`

```sql
CREATE TABLE order_items (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  order_id BIGINT NOT NULL,
  menu_item_id BIGINT NOT NULL,
  quantity INT NOT NULL,
  unit_price DECIMAL(12,2) NOT NULL,
  FOREIGN KEY (order_id) REFERENCES orders(order_id),
  FOREIGN KEY (menu_item_id) REFERENCES menu_items(id),
  CHECK (quantity > 0),
  CHECK (unit_price >= 0)
);
```

## 9) `order_status_history`

```sql
CREATE TABLE order_status_history (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  order_id BIGINT NOT NULL,
  status VARCHAR(30) NOT NULL,
  changed_at DATETIME(6) NOT NULL,
  FOREIGN KEY (order_id) REFERENCES orders(order_id)
);
```

## 10) `payments`

```sql
CREATE TABLE payments (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  order_id BIGINT NOT NULL UNIQUE,
  status VARCHAR(30) NOT NULL,
  FOREIGN KEY (order_id) REFERENCES orders(order_id)
);
```

## 11) `payment_events`

```sql
CREATE TABLE payment_events (
  event_id VARCHAR(128) PRIMARY KEY,
  order_id BIGINT NOT NULL,
  received_at DATETIME(6) NOT NULL,
  status VARCHAR(30) NOT NULL,
  FOREIGN KEY (order_id) REFERENCES orders(order_id)
);
```

## 12) `deliveries`

```sql
CREATE TABLE deliveries (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  order_id BIGINT NOT NULL UNIQUE,
  rider_id BIGINT,
  assigned_at DATETIME(6),
  completed_at DATETIME(6),
  FOREIGN KEY (order_id) REFERENCES orders(order_id),
  FOREIGN KEY (rider_id) REFERENCES riders(id)
);

CREATE INDEX idx_deliveries_rider ON deliveries(rider_id, completed_at);
```

## 13) `delivery_offers`

```sql
CREATE TABLE delivery_offers (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  order_id BIGINT NOT NULL,
  rider_id BIGINT NOT NULL,
  status VARCHAR(30) NOT NULL,
  expires_at DATETIME(6) NOT NULL,
  created_at DATETIME(6) NOT NULL,
  FOREIGN KEY (order_id) REFERENCES orders(order_id),
  FOREIGN KEY (rider_id) REFERENCES riders(id)
);

CREATE INDEX idx_offers_order ON delivery_offers(order_id, status);
CREATE INDEX idx_offers_rider ON delivery_offers(rider_id, status, expires_at);
```

---

## Optional dummy data inserts (manual SQL)

> The app can auto-seed demo rows when `DEMO_SEED_ENABLED=true` using `DemoDataBootstrap`.

```sql
-- CUSTOMER user
INSERT INTO users (email, password_hash, role, created_at)
VALUES ('demo.customer@tomato.live', '$2a$10$replace-with-bcrypt', 'CUSTOMER', NOW(6));

-- RESTAURANT user
INSERT INTO users (email, password_hash, role, created_at)
VALUES ('demo.restaurant@tomato.live', '$2a$10$replace-with-bcrypt', 'RESTAURANT', NOW(6));

-- RIDER user
INSERT INTO users (email, password_hash, role, created_at)
VALUES ('demo.rider@tomato.live', '$2a$10$replace-with-bcrypt', 'RIDER', NOW(6));
```
