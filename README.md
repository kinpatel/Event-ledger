# Event Ledger

A financial transaction event ledger built as two independently deployable microservices.

## Architecture

```
                        ┌─────────────────────────────────────────┐
External Client         │             Event Gateway               │
─────────────▶  POST /events          port 8080                   │
               GET /events/{id}        │                           │
               GET /events?account=    │  Resilience4j             │
                        │              │  circuit breaker          │
                        │              ▼                           │
                        │  ┌──────────────────────┐               │
                        │  │   H2 in-memory DB    │               │
                        │  │   (events table)     │               │
                        │  └──────────────────────┘               │
                        └──────────────┬──────────────────────────┘
                                       │ POST /accounts/{id}/transactions
                                       │ (traceparent header propagated)
                                       ▼
                        ┌─────────────────────────────────────────┐
                        │          Account Service                │
                        │             port 8081                   │
                        │                                         │
                        │  GET /accounts/{id}/balance             │
                        │  GET /accounts/{id}                     │
                        │                                         │
                        │  ┌──────────────────────┐               │
                        │  │   H2 in-memory DB    │               │
                        │  │  (accounts +         │               │
                        │  │   transactions)      │               │
                        │  └──────────────────────┘               │
                        └─────────────────────────────────────────┘
```

**Event Gateway** (port 8080) is the public-facing entry point. It validates incoming events, enforces idempotency, persists event records, and forwards transactions to the Account Service. It owns circuit-breaking and distributed tracing propagation.

**Account Service** (port 8081) is an internal service. It manages account state and computes balances via aggregate queries. It is not directly accessible to external clients.

Each service has its own independent H2 in-memory database — no shared state.

---

## Prerequisites

- JDK 21
- Maven 3.9+
- Docker and Docker Compose (for containerized run)
- `curl` + `jq` (for smoke tests)

---

## Docker Compose (recommended)

```bash
docker-compose up --build
```

Both services start automatically. The Gateway waits for the Account Service to be healthy before accepting traffic.

- Event Gateway: http://localhost:8080
- Account Service: http://localhost:8081

To stop and remove containers:

```bash
docker-compose down
```

> Data is stored in-memory and does not persist across container restarts.

---

## Manual Local Run (two terminals)

**Terminal 1 — Account Service:**

```bash
cd account-service
mvn spring-boot:run
# Listening on http://localhost:8081
```

**Terminal 2 — Event Gateway:**

```bash
cd event-gateway
ACCOUNT_SERVICE_URL=http://localhost:8081 mvn spring-boot:run
# Listening on http://localhost:8080
```

---

## Running Tests

```bash
# Event Gateway tests (validation, idempotency, ordering, circuit breaker, trace propagation)
cd event-gateway
mvn test

# Account Service tests (balance computation, apply logic)
cd account-service
mvn test
```

Tests use WireMock and H2 — no external dependencies required.

---

## Smoke Test

A self-verifying smoke test script covers the full happy path, idempotency, validation, and health checks:

```bash
# Against a local run or Docker Compose
./scripts/smoke-test.sh

# Against custom hosts
./scripts/smoke-test.sh --gateway-url http://localhost:8080 --account-url http://localhost:8081
```

The script exits 0 on success and 1 on any failure, making it CI-friendly.

### Manual curl examples

With the system running (either via Docker Compose or locally):

```bash
# Submit a CREDIT event
curl -s -X POST http://localhost:8080/events \
  -H "Content-Type: application/json" \
  -d '{
    "eventId": "evt-001",
    "accountId": "acct-123",
    "type": "CREDIT",
    "amount": 150.00,
    "currency": "USD",
    "eventTimestamp": "2026-05-15T14:00:00Z"
  }' | jq .
# Expected: 201 Created

# Submit a DEBIT event
curl -s -X POST http://localhost:8080/events \
  -H "Content-Type: application/json" \
  -d '{
    "eventId": "evt-002",
    "accountId": "acct-123",
    "type": "DEBIT",
    "amount": 50.00,
    "currency": "USD",
    "eventTimestamp": "2026-05-15T14:01:00Z"
  }' | jq .
# Expected: 201 Created

# Check balance — should be 100.00 (150 CREDIT - 50 DEBIT)
curl -s http://localhost:8081/accounts/acct-123/balance | jq .

# List events sorted by business timestamp
curl -s "http://localhost:8080/events?account=acct-123" | jq .

# Test idempotency — resubmit evt-001, expect 200 (not 201)
curl -s -o /dev/null -w "%{http_code}" -X POST http://localhost:8080/events \
  -H "Content-Type: application/json" \
  -d '{
    "eventId": "evt-001",
    "accountId": "acct-123",
    "type": "CREDIT",
    "amount": 150.00,
    "currency": "USD",
    "eventTimestamp": "2026-05-15T14:00:00Z"
  }'
# Expected: 200

# Health checks
curl -s http://localhost:8080/actuator/health | jq .
curl -s http://localhost:8081/actuator/health | jq .
```

---

## Resiliency: Circuit Breaker

The Event Gateway uses a **Resilience4j circuit breaker** on all calls to the Account Service.

When the Account Service fails repeatedly (≥60% of 5 calls), the circuit opens and all subsequent write requests fail fast with `503 Service Unavailable` — no hanging connections, no compounding load on a struggling service. After 30 seconds the circuit moves to half-open and sends a single probe request through. If it succeeds, the circuit closes and normal traffic resumes.

Read endpoints (`GET /events/{id}`, `GET /events?account=`) are unaffected — they serve directly from the Gateway's local store regardless of circuit state.

If the Account Service is fully down, a retry policy with backoff wastes several seconds per request across every retry attempt before finally returning `503` — and every client waits that full duration independently. A circuit breaker solves this: after a few failures it stops attempting entirely and fast-fails in milliseconds, protecting both the caller and the downstream service from compounding load.

Callers can safely retry `POST /events` after receiving a `503` — `eventId` deduplication ensures the same event is never double-applied.

---

## Environment Variables

| Variable | Service | Default | Description |
|----------|---------|---------|-------------|
| `ACCOUNT_SERVICE_URL` | event-gateway | `http://account-service:8081` | Base URL for Account Service |
| `SERVER_PORT` | both | `8080` / `8081` | HTTP port override |
