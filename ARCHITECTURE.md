# Architecture

Tomato Live is a single-deployable Spring Boot 4.2.1 modular monolith backed by PostgreSQL 17 (source of truth for orders, offers, capacity, and jobs) and Redis 7 GEO (high-frequency rider location pings and nearest-rider search).

## High-level flow

```mermaid
flowchart LR
    C[Customer] -->|POST /api/orders + Idempotency-Key| API[Spring Boot 4 API]
    P[Payment Provider] -->|HMAC Webhook| API
    R[Restaurant] -->|ACCEPTED / READY| API
    D[Rider] -->|POST /api/locations/ping| REDIS[(Redis 7 GEO)]
    API --> PG[(PostgreSQL 17)]
    W[DispatchWorkerService] -->|SKIP LOCKED| PG
    W -->|GEOSEARCH 3→8 km| REDIS
    W -->|Insert 30s PENDING offer| PG
    D -->|POST /api/offers/:id/accept| API
    API -->|SSE /api/orders/:id/track| C
```

## Module structure & SOLID mapping

| Module | Responsibilities | Key SOLID Abstractions |
|---|---|---|
| `auth` | Registration, login, JWT filter | `TokenIssuer` / `TokenVerifier`, `UserReader` / `UserWriter`, `RoleProfileProvisioner` |
| `order` | Order creation, idempotency, state machine | `OrderReader` / `OrderWriter`, `IdempotencyStore`, `RequestHasher`, `OrderSideEffectHandler`, `OrderStateMachine` |
| `payment` | Raw-body HMAC verification, event dedupe | `WebhookSignatureVerifier`, `PaymentEventStore` |
| `location` | Redis GEO pings, offline eviction (> 60 s) | `LocationWriter`, `LocationReader`, `OfflineRiderCleaner` |
| `dispatch` | Job claiming, radius widening, accept, expiry | `DispatchJobStore`, `OfferStore`, `RiderCapacityStore`, `OrderAssignmentStore` |
| `tracking` | Haversine ETA calculation, SSE streaming | `EtaCalculator`, `SseHub` |
| `support` | Delay detection & customer Q&A | `DelayReasonRule` (OCP strategies), `SupportResponder` (`TemplateSupportResponder` fallback) |
| `eval` | Env-flagged actor seeding | Delegates to `AuthService` |
| `common` | Error format, OpenAPI config, scheduling | `GlobalExceptionHandler`, `ErrorResponse`, `ApiException` |

## Concurrency & lock ordering

To prevent deadlocks, every transaction that touches multiple core rows locks them in the exact order:

```text
order  ->  offer  ->  rider
```

## Walkthrough answers

### How do you prevent double assignment?
Three database-enforced layers hold even with multiple app workers:
1. Partial unique index on `offers (order_id) WHERE status = 'PENDING'` (at most one pending offer per order).
2. Conditional accept updates in a single transaction:
   - `UPDATE offers SET status='ACCEPTED' WHERE id=? AND rider_id=? AND status='PENDING' AND expires_at > now()`
   - `UPDATE orders SET rider_id=? WHERE id=? AND rider_id IS NULL AND status='READY'`
3. Capacity reservation `UPDATE riders SET load = load + 1 WHERE user_id = ? AND load < capacity` backed by `CHECK (load BETWEEN 0 AND capacity)`.

### What happens if a rider accepts after the 30-second timeout?
The conditional offer update requires `status = 'PENDING' AND expires_at > now()`, so it updates 0 rows, rolls back, and returns **`409 Conflict`** even if the background expiry job has not run yet.

### How do location writes scale?
Location pings go **only** to Redis (`GEOADD riders:geo` and `ZADD riders:seen`), never PostgreSQL. At 5,000 riders pinging every 5 s, that is ~1,000 writes/s. To scale further:
- Batch pings or pipeline Redis writes
- Shard `riders:geo` keys by city/zone
- Add Redis Pub/Sub to fan out SSE updates across multiple app instances
