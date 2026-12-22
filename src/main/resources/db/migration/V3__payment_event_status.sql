ALTER TABLE payment_events ADD COLUMN status VARCHAR(30);
UPDATE payment_events e JOIN payments p ON p.order_id = e.order_id SET e.status = p.status;
ALTER TABLE payment_events MODIFY status VARCHAR(30) NOT NULL;