# AI Usage Log

| Day | Scope | Notes |
|---|---|---|
| Day 1 | Spring Boot 4.2.1 scaffold, Flyway V1 schema, JWT auth, SOLID refactor | Verified latest GA versions from Maven Central (`spring-boot-starter-parent:4.2.1`, `springdoc-openapi-starter-webmvc-ui:3.3.1`, `jjwt:0.13.0`) and confirmed tests pass offline |
| Day 2 | Order creation with `Idempotency-Key`, state machine, HMAC payment webhook | Exhaustive test covers all 36 `(from, to)` transition pairs, role/guard checks, constant-time HMAC compare, and `409` replay behavior |
| Day 3 | Redis GEO locations, offline cleanup, dispatch worker, offers, expiry | Added G1 concurrency race tests (`10` concurrent accepts → 1 win / 9 conflicts; `12` concurrent slot reserves on capacity 2 → 2 reserved) |
| Day 4 | SSE tracking, Haversine ETA, support delay rules, simulator | Verified all 7 rule-based delay detectors and ownership enforcement on SSE & support endpoints; added stdlib-only `scripts/simulate.py` |
| Day 5 | Docs, `Dockerfile`, SQL invariant checks, secret scan | Added `README.md`, `ARCHITECTURE.md`, `scripts/check_invariants.sql`, and multi-stage `Dockerfile`; scanned git history for leaked secrets |
