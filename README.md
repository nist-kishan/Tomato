# Tomato Live 🍅

**Real-Time Food Delivery & Intelligent Rider Dispatch System**

Tomato Live is a Spring Boot backend built for high-concurrency food delivery dispatch, live rider tracking, verified payment processing, and grounded AI customer support. It solves the core dispatch problem: when a restaurant marks an order `READY`, the nearest online rider must be offered the delivery within seconds, without ever assigning one order to two riders or exceeding a rider's carry capacity.

> **Scale note:** The architecture is designed around a single-city target of **50,000 orders/day** (~0.58 orders/sec average, with bursty meal-time peaks) as a **design objective**, not a claimed sustained 24-hour benchmark.

---

## Key Features

- **JWT Authentication & Role-Based Access Control:** Stateless Bearer JWT authentication (with issuer verification `iss=tomato-live`) for `CUSTOMER`, `RESTAURANT`, `RIDER`, and `ADMIN`. Public self-registration blocks `ADMIN`. All resource endpoints enforce role and ownership checks.
- **Order Lifecycle & State Machine:** Centralized rules in `OrderStateMachine` enforce `PLACED → ACCEPTED → READY → PICKED_UP → DELIVERED` plus controlled cancellation rules and payment/assignment guards.
- **Idempotent Order Creation:** `POST /api/orders` supports the `Idempotency-Key` header using SHA-256 request hashing and PostgreSQL uniqueness constraints—replaying the same payload returns `200 OK` with the original order; reusing a key with a different payload returns `409 Conflict`.
- **Geospatial Rider Tracking (Redis GEO):** Rider coordinate pings validate finite coordinates (`[-90, 90]`, `[-180, 180]`) and write to Redis `riders:geo` (GEO set) and `riders:seen` (sorted set of epoch-second timestamps).
- **Automatic Offline Detection:** A scheduled cleanup job (`OfflineRiderCleanupJob`) runs every 5 seconds and evicts riders silent for **60 seconds** from both `riders:geo` and `riders:seen` so stale riders never receive new offers.
- **Async Queue-Driven Dispatch:** Orders transitioning to `READY` enqueue a row in PostgreSQL `dispatch_jobs`. A background worker claims due jobs using `FOR UPDATE SKIP LOCKED` outside the HTTP request lifecycle.
- **Nearest Available Rider Selection:** Searches Redis GEO within `3.0 km` (widening to `8.0 km`), skips riders already offered the order, and checks online freshness with a batched `ZMSCORE` lookup.
- **Concurrency-Safe Capacity & Assignment:** Atomically reserves capacity (`load = load + 1 WHERE load < capacity`), uses conditional updates on offer acceptance, enforces database check constraints (`0 <= load <= capacity`), and uses partial unique indexes to prevent duplicate active assignments.
- **Offer Expiration & Reassignment:** Unanswered `PENDING` offers expire after **30 seconds**. On expiry, the reserved rider slot is released once and the job is retried for the next eligible rider (5-second retry delay when no rider is available).
- **Real-Time Tracking via SSE:** `GET /api/orders/{id}/track` opens an authenticated Server-Sent Events stream emitting `snapshot` (including restaurant coordinates), `status`, `location`, `eta`, and `heartbeat` events. Connection limits (`10` per order, `500` global) prevent thread/heap exhaustion.
- **ETA Calculation:** `HaversineEtaCalculator` computes ETA from actual rider/restaurant/drop coordinates using Haversine distance multiplied by a `1.3` road factor at `20 km/h`, plus remaining prep time (`12 min` default) before pickup.
- **Payment Webhooks (HMAC-SHA256):** Raw-body HMAC-SHA256 signature verification (`X-Signature: t=<unix>,v1=<hex>`) using constant-time comparison, timestamp window validation, replay rejection (`409`), amount matching, and `CANCELLED`/`PAID` state guards. Optional Razorpay webhook endpoint (`/api/payments/webhook/razorpay`) is also implemented.
- **Grounded AI Customer Support:** `POST /api/support/ask` verifies order ownership (`CUSTOMER` owner or `ADMIN`), fetches authoritative order/rider data from PostgreSQL, evaluates deterministic delay rules (`DelayReasonEvaluator`), and calls OpenRouter (`OpenRouterSupportResponder`) with a configurable timeout (`LLM_TIMEOUT_SECONDS`, default `4s`) and automatic fallback to `TemplateSupportResponder`.
- **Evaluation Hooks & OpenAPI Docs:** `POST /api/eval/actors` is gated behind `EVAL_HOOKS_ENABLED=true`. Interactive Swagger UI is served at `/docs` (raw spec at `/v3/api-docs`).

---

## System Architecture

Core order-to-delivery flow:

`Customer → Order API → PostgreSQL → dispatch_jobs Queue → Dispatch Worker → Rider`

```mermaid
flowchart LR
    C[Customer] -->|POST /api/orders + Idempotency-Key| API[Spring Boot API]
    P[Payment Provider] -->|POST /api/payments/webhook + HMAC| API
    R[Rider] -->|POST /api/riders/:id/location| API
    REST[Restaurant] -->|POST /api/orders/:id/status| API

    API -->|Orders, Offers, Jobs, Payments| PG[(PostgreSQL 17)]
    API -->|GEOADD riders:geo & ZADD riders:seen| REDIS[(Redis 7)]
    API -->|SSE /api/orders/:id/track| C
    API -->|POST /api/support/ask| LLM[OpenRouter LLM + Template Fallback]

    W[Dispatch Worker] -->|FOR UPDATE SKIP LOCKED| PG
    W -->|GEOSEARCH 3km / 8km + ZMSCORE| REDIS
    W -->|Reserve slot & create 30s offer| PG
```

- **Location Ingestion:** `LocationController` validates coordinates and writes to Redis GEO (`riders:geo`) + last-seen ZSET (`riders:seen`). `OfflineRiderCleanupJob` evicts riders inactive for 60 seconds.
- **Payment Webhook Flow:** `PaymentWebhookController` reads raw `byte[]` request bytes, parses `X-Signature: t=<unix>,v1=<hex>` (or legacy `X-Tomato-Timestamp` / `X-Tomato-Signature` headers), verifies HMAC-SHA256, records the unique event ID in `payment_events`, and marks the order `PAID`.
- **Dispatch Worker:** `DispatchScheduler` triggers `DispatchWorkerService`, which claims due `dispatch_jobs` rows via `FOR UPDATE SKIP LOCKED`, expires stale offers, finds the nearest online rider, reserves one capacity slot, and inserts a 30-second `PENDING` offer.
- **Realtime Tracking Gateway:** `TrackingController` authorizes the customer owner or `ADMIN`, sends an initial `snapshot` via `SseHub`, and `TrackingBroadcastJob` pushes live `status`, `location`, `eta`, and `heartbeat` updates.
- **AI Support Integration:** `SupportService` loads real PostgreSQL state and delay classifications, then passes grounded context to `OpenRouterSupportResponder` (falling back to `TemplateSupportResponder` on blank API key, timeout, or invalid model response).

---

## Technology Stack

| Layer | Technology |
|---|---|
| Language & Runtime | Java 21 |
| Backend Framework | Spring Boot `4.2.1` (Spring Framework 7, Spring MVC, Spring Security, Spring Validation, Spring Actuator) |
| Database & Migrations | PostgreSQL 17, Hibernate 7 / Spring Data JPA (`EntityManager`, `ddl-auto: validate`), Flyway (`flyway-database-postgresql`) |
| Geospatial & Presence Store | Redis 7 (`spring-boot-starter-data-redis`) |
| Queue / Background Dispatch | PostgreSQL-backed `dispatch_jobs` table (`FOR UPDATE SKIP LOCKED`) + Spring Scheduling |
| Authentication | Stateless JWT via JJWT `0.13.0` (`BCryptPasswordEncoder` for passwords) |
| Realtime Communication | Server-Sent Events (SSE via Spring `SseEmitter`) |
| AI Integration | OpenRouter Chat Completions API (Java `HttpClient`, configurable timeout) + deterministic `TemplateSupportResponder` fallback |
| API Documentation | springdoc-openapi `3.3.1` (Swagger UI at `/docs`, OpenAPI JSON at `/v3/api-docs`) |
| Build & Testing | Maven, JUnit 5, Spring Boot Test / MockMvc, Python simulation script (`scripts/simulate.py`) |
| Containerization | Docker (`server/Dockerfile`), Docker Compose (`docker-compose.yml`) |

---

## Order Lifecycle

Allowed transitions are enforced centrally by `OrderStateMachine`:

```text
PLACED ──(PAID, RESTAURANT)──► ACCEPTED ──(RESTAURANT)──► READY ──(assigned RIDER)──► PICKED_UP ──(assigned RIDER)──► DELIVERED
```

| Transition | Allowed Roles | Guards / Side Effects |
|---|---|---|
| `PLACED → ACCEPTED` | `RESTAURANT` (owner) | Requires `payment_status == PAID` (`409 PAYMENT_REQUIRED` otherwise) |
| `ACCEPTED → READY` | `RESTAURANT` (owner) | Enqueues a dispatch job (`CREATE_DISPATCH_JOB`) |
| `READY → PICKED_UP` | `RIDER` | Requires caller to be the assigned rider |
| `PICKED_UP → DELIVERED` | `RIDER` | Requires caller to be the assigned rider; releases rider capacity (`RELEASE_RIDER_CAPACITY`) |
| `PLACED → CANCELLED` | `CUSTOMER` (owner), `RESTAURANT` (owner), `ADMIN` | None |
| `ACCEPTED → CANCELLED` | `RESTAURANT` (owner), `ADMIN` | Expires pending offers, removes dispatch job, releases reserved rider capacity |
| `READY → CANCELLED` | `RESTAURANT` (owner), `ADMIN` | Expires pending offers, removes dispatch job, releases reserved rider capacity |

Any other transition pair returns `409 Conflict` (`INVALID_TRANSITION`). Errors follow a single consistent envelope:

```json
{
  "error": {
    "code": "INVALID_TRANSITION",
    "message": "Transition from PLACED to DELIVERED is not allowed",
    "details": {}
  }
}
```

---

## API Documentation

Interactive OpenAPI / Swagger UI is served at **`http://localhost:8080/docs`** (raw JSON at **`/v3/api-docs`**).

All endpoints except `/api/auth/register`, `/api/auth/login`, `/api/restaurants`, `/api/payments/webhook/**`, `/api/eval/actors` (when enabled), `/actuator/health`, `/docs`, and `/v3/api-docs` require `Authorization: Bearer <jwt>`.

| Method | Endpoint | Auth / Role | Purpose |
|---|---|---|---|
| `POST` | `/api/auth/register` | Public | Register `CUSTOMER`, `RESTAURANT`, or `RIDER` (`ADMIN` blocked) |
| `POST` | `/api/auth/login` | Public | Authenticate and issue JWT |
| `GET` | `/api/auth/me` | Authenticated | Return current principal |
| `GET` | `/api/restaurants` | Public | List restaurants |
| `POST` | `/api/orders` | `CUSTOMER` | Create order (supports `Idempotency-Key` header) |
| `GET` | `/api/orders` | Authenticated | List orders scoped to caller role |
| `GET` | `/api/orders/{id}` | Owner / `ADMIN` | Get order details (`id`, `status`, `total`, coordinates, timestamps) |
| `POST` | `/api/orders/{id}/status` | Role-guarded | Update order status (alias: `POST /api/orders/{id}/transition`) |
| `GET` | `/api/orders/{id}/track` | `CUSTOMER` owner / `ADMIN` | Live SSE tracking stream (`text/event-stream`) |
| `POST` | `/api/riders/{id}/location` | `RIDER` self / `ADMIN` | Update rider lat/lng in Redis GEO (alias: `POST /api/locations/ping`) |
| `GET` | `/api/riders/me` | `RIDER` | Get authenticated rider profile (`id`, `capacity`, `load`) |
| `GET` | `/api/riders/{id}/offers` | `RIDER` self / `ADMIN` | List pending offers (`{"offers":[{"offer_id","order_id"}]}`; alias: `GET /api/offers`) |
| `POST` | `/api/riders/{id}/offers/{offerId}/accept` | `RIDER` self / `ADMIN` | Atomically accept a pending offer (alias: `POST /api/offers/{id}/accept`) |
| `POST` | `/api/payments/webhook` | HMAC-SHA256 | Process payment event (`X-Signature: t=<unix>,v1=<hex>`) |
| `POST` | `/api/payments/webhook/razorpay` | Razorpay HMAC | Process Razorpay webhook (`X-Razorpay-Signature`, `X-Razorpay-Event-Id`) |
| `POST` | `/api/support/ask` | `CUSTOMER` owner / `ADMIN` | Grounded AI customer support (`{"order_id","question"}`) |
| `POST` | `/api/eval/actors` | Enabled flag only | Batch-create test actors (`EVAL_HOOKS_ENABLED=true`) |
| `GET` | `/api/admin/dashboard` | `ADMIN` | Aggregate order, dispatch, and invariant metrics |
| `GET` | `/api/admin/users` | `ADMIN` | List users (without password hashes) |

### Example Requests

**Create an order (idempotent):**
```bash
curl -X POST http://localhost:8080/api/orders \
  -H "Authorization: Bearer $CUSTOMER_TOKEN" \
  -H "Idempotency-Key: order-key-001" \
  -H "Content-Type: application/json" \
  -d '{"restaurantId":"<uuid>","total":15000,"dropLat":12.975,"dropLng":77.600}'
```

**Provision evaluation actors (when `EVAL_HOOKS_ENABLED=true`):**
```bash
curl -X POST http://localhost:8080/api/eval/actors \
  -H "Content-Type: application/json" \
  -d '{"riders":5,"restaurants":2,"customers":5,"near":{"lat":12.9716,"lng":77.5946},"rider_capacity":2}'
```

---

## Setup and Installation

### Prerequisites
- **Java 21+**
- **Maven 3.9+**
- **Docker & Docker Compose** (for PostgreSQL 17 and Redis 7)

### 1. Clone the repository
```bash
git clone https://github.com/nist-kishan/Tomato.git
cd Tomato
```

### 2. Configure environment variables
Copy `.env.example` to `.env` and fill in your values (never commit `.env`):
```bash
cp .env.example .env
```

### 3. Start PostgreSQL 17 and Redis 7
```bash
docker compose up -d
```
> If port `5432` is already occupied on your host, start with `POSTGRES_PORT=5433 docker compose up -d` and point `DATABASE_URL` to port `5433`.

### 4. Run the backend (local Maven)
```bash
cd server
mvn spring-boot:run
```
Flyway automatically runs `V1__init_schema.sql` on startup. The server listens on `SERVER_PORT` (default `8080`).

### 5. Run with Docker
```bash
docker build -t tomato-live server/
docker run --rm -p 8080:8080 --env-file .env tomato-live
```

For production deployments, run with `SPRING_PROFILES_ACTIVE=prod` so `application-prod.yml` and `ProductionSecretValidator` enforce non-default, strong values for `JWT_SECRET` and `PAYMENT_WEBHOOK_SECRET`.

---

## Environment Variables

| Variable | Description | Required |
|---|---|---|
| `DATABASE_URL` | PostgreSQL JDBC URL (default `jdbc:postgresql://localhost:5432/tomato`) | Yes in prod (has dev default) |
| `DATABASE_USERNAME` | PostgreSQL username (default `tomato`) | Yes in prod (has dev default) |
| `DATABASE_PASSWORD` | PostgreSQL password (dev default in `application.yml`) | Yes in prod (has dev default) |
| `DB_POOL_SIZE` | HikariCP max pool size (default `20`) | No |
| `REDIS_URL` | Redis connection URL (default `redis://localhost:6379`) | Yes in prod (has dev default) |
| `JWT_SECRET` | HMAC signing secret for JWTs (≥ 32 chars) | **Yes** (enforced in `prod`) |
| `JWT_EXPIRATION_SECONDS` | JWT lifetime in seconds (default `86400`) | No |
| `PAYMENT_WEBHOOK_SECRET` | Shared HMAC-SHA256 secret for `POST /api/payments/webhook` | **Yes** (enforced in `prod`) |
| `RAZORPAY_WEBHOOK_SECRET` | Secret for `POST /api/payments/webhook/razorpay` | Only if using Razorpay |
| `EVAL_HOOKS_ENABLED` | Enables `POST /api/eval/actors` when `true` (default `false`) | No |
| `LLM_API_KEY` | OpenRouter API key for AI support (falls back to template responder when blank) | No |
| `LLM_BASE_URL` | LLM chat completions endpoint (default `https://openrouter.ai/api/v1/chat/completions`) | No |
| `LLM_MODEL` | Model identifier (default `openrouter/free`) | No |
| `LLM_TIMEOUT_SECONDS` | Timeout before template fallback (default `4`) | No |
| `SERVER_PORT` | HTTP server port (default `8080`) | No |
| `SWAGGER_ENABLED` | Enable/disable `/docs` and `/v3/api-docs` in `prod` (default `true`) | No |

---

## Testing

### Automated Test Suite
```bash
cd server
mvn test
```

Latest verified run: **`85` tests run, `0` failures, `0` errors, `0` skipped** (covering auth/JWT, production secret validation, admin endpoints, all 36 order state-machine transition pairs, idempotent order creation, HMAC-SHA256 & Razorpay webhooks, location validation, dispatch concurrency & offer acceptance, Haversine ETA, SSE tracking authorization, delay reason rules, and OpenRouter timeout/malformed-response fallback).

### Key Test Suites
- **State Machine & Idempotency:** `OrderStateMachineTest`, `OrderServiceTest`
- **Dispatch Concurrency & Offers:** `DispatchConcurrencyTest`, `DispatchWorkerServiceTest`, `OfferServiceTest`, `OfferControllerTest`
- **Payment Webhook Security:** `HmacWebhookSignatureVerifierTest`, `PaymentWebhookControllerTest`, `RazorpayWebhookControllerTest`
- **Tracking & ETA:** `HaversineEtaCalculatorTest`, `TrackingControllerTest`
- **AI Support & Fallback:** `DelayReasonEvaluatorTest`, `OpenRouterSupportResponderTest`, `SupportControllerTest`
- **Auth & Secret Validation:** `AuthControllerTest`, `JwtServiceTest`, `ProductionSecretValidatorTest`, `EvalActorsControllerTest`

### Simulation & SQL Invariant Verification
```bash
# Run load simulator against a running backend (requires EVAL_HOOKS_ENABLED=true)
python scripts/simulate.py --orders 200 --riders 100

# Verify database invariants (every query must return 0 rows)
docker exec -i tomato-postgres psql -U tomato -d tomato < scripts/check_invariants.sql
```

`scripts/check_invariants.sql` checks five invariants: at most one `PENDING` offer per order, at most one `ACCEPTED` offer per order, `0 <= load <= capacity` for all riders, consistent `orders.rider_id` vs accepted offers, and no orphan `dispatch_jobs` for delivered/cancelled/assigned orders.

---

## Hackathon Design Considerations

- **Preventing Duplicate Assignment:** `dispatch_jobs` uses `FOR UPDATE SKIP LOCKED` so concurrent workers never claim the same job. Partial unique indexes in PostgreSQL prevent multiple `PENDING` or `ACCEPTED` offers per order.
- **Concurrent Offer Acceptance:** Acceptance executes in a transaction using conditional updates and consistent lock ordering (`order → offer → rider`), returning `409 Conflict` to losing/duplicate attempts.
- **Enforcing Rider Capacity:** Capacity is reserved atomically (`UPDATE riders SET load = load + 1 WHERE user_id = ? AND load < capacity`) and protected by a database check constraint (`0 <= load <= capacity`).
- **Handling Expired Offers:** Offers carry a 30-second TTL (`expires_at`). When expired, capacity is released exactly once and the dispatch job is rescheduled to try the next eligible rider.
- **Detecting Offline Riders:** Rider pings update `riders:seen` with epoch seconds. `OfflineRiderCleanupJob` evicts riders inactive for 60 seconds from both `riders:geo` and `riders:seen`.
- **Scaling Location Writes & Dispatch:** Frequent location pings hit Redis GEO in memory rather than PostgreSQL, while dispatch runs asynchronously off `dispatch_jobs` so HTTP requests never block on rider matching.

---

## Project Status

| Area | Status | Notes |
|---|---|---|
| JWT Auth, RBAC, Admin & Eval Hooks | **Implemented** | All 4 roles enforced; `ProductionSecretValidator` active under `prod` profile |
| Order State Machine & Idempotency | **Implemented** | All 36 transition pairs tested; `Idempotency-Key` SHA-256 checks active |
| Rider Locations (Redis GEO) & 60s Eviction | **Implemented** | Coordinate validation + scheduled cleanup verified live |
| Async Dispatch, Offers & 30s Expiry | **Implemented** | `SKIP LOCKED` worker, atomic capacity, cancellation cleanup, SQL invariants verified |
| SSE Live Tracking & Haversine ETA | **Implemented** | Snapshot + live updates + connection caps + authorization |
| Payment Webhooks (HMAC-SHA256 & Razorpay) | **Implemented** | Constant-time raw-body check, replay `409`, amount & state guards |
| Grounded AI Support & Delay Classification | **Implemented** | Deterministic delay rules + OpenRouter `4s` timeout + template fallback |
| Testcontainers Postgres Race Suite | **Pending** | Current `mvn test` concurrency tests use in-memory fakes; live Postgres invariants verified via `scripts/check_invariants.sql` |
| Batching, Surge Assignment, Rate Limiting | **Not Implemented** | Out of core scope (optional bonus items) |
| Public Cloud Deployment | **Pending** | Ready to deploy via `server/Dockerfile` with required env vars |
