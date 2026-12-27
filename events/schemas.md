# Event schemas (JSON)

All events carry `event_id`, `event_type`, `occurred_at`, `aggregate_key` (product ID), and `schema_version: 1`. Partition Kafka by `aggregate_key` to preserve per-product order.

## InventoryReserved
```json
{"event_id":"uuid","event_type":"InventoryReserved","occurred_at":"ISO-8601","aggregate_key":"product-1","schema_version":1,"data":{"reservation_id":"uuid","store_id":"store-1","product_id":"product-1","qty":1,"expires_at":"ISO-8601"}}
```
## ReservationExpired
```json
{"event_id":"uuid","event_type":"ReservationExpired","occurred_at":"ISO-8601","aggregate_key":"product-1","schema_version":1,"data":{"reservation_id":"uuid","product_id":"product-1"}}
```
## CheckoutStarted
```json
{"event_id":"uuid","event_type":"CheckoutStarted","occurred_at":"ISO-8601","aggregate_key":"product-1","schema_version":1,"data":{"order_id":"uuid","reservation_id":"uuid"}}
```
## OrderConfirmed
```json
{"event_id":"uuid","event_type":"OrderConfirmed","occurred_at":"ISO-8601","aggregate_key":"product-1","schema_version":1,"data":{"order_id":"uuid","reservation_id":"uuid"}}
```
## OrderFailed
```json
{"event_id":"uuid","event_type":"OrderFailed","occurred_at":"ISO-8601","aggregate_key":"product-1","schema_version":1,"data":{"order_id":"uuid","reason":"payment failed"}}
```

The `outbox_events` table is committed in the same DB transaction as the state change. A production Kafka relay should publish the rows, mark them published only after broker acknowledgement, and use event IDs for consumer deduplication.
