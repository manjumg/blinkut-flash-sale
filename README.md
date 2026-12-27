# Blinkut Flash Sale — rapid submission MVP

Java 17 / Spring Boot 3 / JPA / MySQL / Kafka-ready Docker Compose.
I built a Flash Sale backend application using Java 17, Spring Boot, Spring Data JPA, and MySQL to handle high-concurrency sale operations.

The application focuses on REST API development, data persistence, input validation, and handling concurrent requests reliably.

I designed the backend architecture with scalability, performance, and data consistency in mind, and documented the architecture and technical trade-offs.

## Run (Docker)
```bash
docker compose up --build
```
API: http://localhost:8080. Health: `/actuator/health`.

## Run locally
```bash
mvn spring-boot:run
```
Defaults to in-memory H2. Set `EVAL_ENABLED=true` for the evaluation seed endpoint.

## Test contract
```bash
curl -X POST localhost:8080/api/eval/setup -H 'Content-Type: application/json' -d '{"store_id":"s1","product_id":"p1","stock":10,"users":5}'
curl -X POST localhost:8080/api/cart/reserve -H 'Content-Type: application/json' -d '{"store_id":"s1","product_id":"p1","qty":1}'
```
Checkout requires `Idempotency-Key`:
```bash
curl -X POST localhost:8080/api/checkout -H 'Content-Type: application/json' -H 'Idempotency-Key: order-request-1' -d '{"reservation_id":"RESERVATION_ID"}'
```
Webhook signature format: `t=<unix seconds>,v1=<hex HMAC-SHA256(secret, "<t>.<raw body>")>`. Default secret is the evaluation secret. Example payload: `{"order_id":"ORDER_ID","payment_status":"SUCCESS"}`. Generate signature with Python:
```python
import time,hmac,hashlib
t=str(int(time.time())); body='{"order_id":"ORDER_ID","payment_status":"SUCCESS"}'
sig=hmac.new(b'whsec_aiopen_r2_test',(t+'.'+body).encode(),hashlib.sha256).hexdigest()
print(f'X-Signature: t={t},v1={sig}')
```

## Important implementation notes / scope
This is a submission-oriented MVP, not a claim that every production-scale requirement is complete. Inventory reservation uses one atomic conditional SQL update (`stock-reserved >= qty`) so concurrent requests cannot reserve beyond stock. Reservation confirmation decrements stock and reserved atomically. TTL cleanup releases expired reservations. Checkout is a minimal saga state machine with signed webhook handling and compensation on failure/expiry. Outbox rows are persisted transactionally; the included relay currently logs rows rather than publishing to Kafka. Kafka is provisioned in Compose as the event backbone for the next integration step. The catalog endpoint currently reads the inventory table directly; add a separate CQRS projection/cache before production. Authentication, API gateway/waiting room, real rate limiting/429, true distributed service separation, consumer deduplication/replay, payment provider simulation, dashboard and AI ops remain extension work.

## Architecture walkthrough
- Consistency: inventory is strongly consistent in the relational DB; catalog is a potentially stale read path in a production CQRS implementation.
- Race: two requests both observe stock, but only one conditional `UPDATE` can satisfy the remaining-stock predicate; DB row locking serializes the updates.
- Broker: Kafka is selected for partitioned event streams, replay and consumer groups. Partition by product ID for ordering.
- 10x: DB write contention on hot product rows is likely first; then connection pool, gateway and broker consumer lag. Scale by sharding inventory by store/product, queueing entrants and tuning DB pools.

## Files
- `openapi.yaml`: API contract
- `events/schemas.md`: event payload contracts
- `scripts/k6-flash-sale.js`: concurrency smoke test
- `docker-compose.yml`: app, MySQL, ZooKeeper and Kafka
