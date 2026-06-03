# Event Ledger — Technical Requirements

## Stack Decisions

| Concern | Choice |
|---|---|
| Language | Java 21 |
| Framework | Spring Boot 3.x |
| Database | H2 (in-memory, embedded per service) |
| ORM | Spring Data JPA + Hibernate |
| HTTP Client | RestClient (Spring 6) |
| Resiliency | Resilience4j — Circuit Breaker |
| Tracing | Micrometer Tracing + OpenTelemetry bridge |
| Logging | Logback + logstash-logback-encoder (JSON) |
| Metrics | Micrometer + Spring Actuator |
| Tests | JUnit 5 + MockMvc + WireMock |
| Container | Docker + Docker Compose |

---

## Services

### Event Gateway (port 8080)
Public-facing. Validates input, enforces idempotency, stores events, calls Account Service.

| Method | Endpoint | Description |
|---|---|---|
| `POST` | `/events` | Submit a transaction event |
| `GET` | `/events/{id}` | Retrieve a single event by ID |
| `GET` | `/events?account={accountId}` | List events for an account, ordered by `eventTimestamp` |
| `GET` | `/actuator/health` | Health check (DB + circuit breaker state) |

### Account Service (port 8081)
Internal only. Manages account state, balances, and transaction history.

| Method | Endpoint | Description |
|---|---|---|
| `POST` | `/accounts/{accountId}/transactions` | Apply a transaction to an account |
| `GET` | `/accounts/{accountId}/balance` | Get current balance |
| `GET` | `/accounts/{accountId}` | Get account details and recent transactions |
| `GET` | `/actuator/health` | Health check (DB connectivity) |

---

## Java / Spring Boot Setup

```xml
<properties>
    <java.version>21</java.version>
    <spring-boot.version>3.3.x</spring-boot.version>
</properties>
```

```yaml
# application.yml (both services)
spring:
  threads:
    virtual:
      enabled: true   # Project Loom virtual threads
```

### Dependencies (both services)
- `spring-boot-starter-web`
- `spring-boot-starter-data-jpa`
- `spring-boot-starter-actuator`
- `spring-boot-starter-validation`
- `com.h2database:h2`

### Additional (event-gateway only)
- `io.github.resilience4j:resilience4j-spring-boot3`
- `io.micrometer:micrometer-tracing-bridge-otel`
- `io.opentelemetry:opentelemetry-exporter-otlp`
- `net.logstash.logback:logstash-logback-encoder`

---

## Data Models

### Event Gateway — `events` table

| Column | Type | Notes |
|---|---|---|
| `event_id` | VARCHAR (PK) | From payload |
| `account_id` | VARCHAR | From payload |
| `type` | VARCHAR | `CREDIT` or `DEBIT` |
| `amount` | DECIMAL | > 0 |
| `currency` | VARCHAR | e.g. `USD` |
| `event_timestamp` | TIMESTAMP | From payload (business time) |
| `metadata` | TEXT | JSON blob, nullable |
| `received_at` | TIMESTAMP | Server arrival time |
| `status` | VARCHAR | `PENDING`, `APPLIED`, `FAILED` |

### Account Service — `accounts` table

| Column | Type | Notes |
|---|---|---|
| `account_id` | VARCHAR (PK) | Auto-created on first transaction |
| `created_at` | TIMESTAMP | |

### Account Service — `transactions` table

| Column | Type | Notes |
|---|---|---|
| `id` | BIGINT (PK) | Auto-generated |
| `account_id` | VARCHAR | FK → accounts |
| `event_id` | VARCHAR (UNIQUE) | Idempotency guard |
| `type` | VARCHAR | `CREDIT` or `DEBIT` |
| `amount` | DECIMAL | |
| `event_timestamp` | TIMESTAMP | Business time from Gateway |

> Balance is always computed as `SUM(amount) WHERE type=CREDIT` − `SUM(amount) WHERE type=DEBIT`. No stored balance column — out-of-order arrival cannot corrupt it.

---

## Core Functionality

### Idempotency
- Gateway checks `event_id` in its `events` table before any processing.
- Duplicate → return `200 OK` with the stored event; skip Account Service call entirely.
- Account Service has a `UNIQUE` constraint on `event_id` in `transactions` as a secondary guard.

### Out-of-order Events
- `event_timestamp` from the payload is stored as-is.
- `GET /events?account=...` sorts by `event_timestamp ASC`, not `received_at`.
- Balance is always a full aggregate query — no running total that can drift.

### Validation (Gateway)
Reject with `400 Bad Request` if:
- Any required field is missing
- `amount` ≤ 0
- `type` is not `CREDIT` or `DEBIT`
- `eventTimestamp` is not a valid ISO 8601 string

Use `@Valid` + Bean Validation annotations on the request DTO.

### `POST /events` Flow

```
Client
  │
  ▼ POST /events
Gateway — validate payload (400 if invalid)
  │
  ├─ Check events table for event_id → 200 if duplicate
  ├─ Insert event row (status = PENDING)
  │
  ▼ POST /accounts/{accountId}/transactions  [+ traceparent header]
Account Service
  ├─ Upsert account row
  ├─ Insert transaction (UNIQUE event_id guard)
  └─ 201 Created
  │
Gateway
  ├─ Update event status = APPLIED
  └─ 201 Created to client
```

---

## Resiliency — Circuit Breaker

**Choice: Resilience4j `@CircuitBreaker`**

**Why:** The Account Service is a synchronous dependency on the critical write path. If it degrades, calls pile up and threads are wasted. The circuit breaker detects the failure pattern and fast-fails with `503` during a cooldown window, then self-heals when the service recovers. Retry is avoided because retrying financial transactions risks double-application without guaranteed idempotency on every leg.

```yaml
resilience4j:
  circuitbreaker:
    instances:
      accountService:
        slidingWindowSize: 5
        failureRateThreshold: 60        # open after 60% of calls fail
        waitDurationInOpenState: 30s
        permittedNumberOfCallsInHalfOpenState: 2
        registerHealthIndicator: true   # exposed via /actuator/health
```

```java
@CircuitBreaker(name = "accountService", fallbackMethod = "accountServiceFallback")
public void applyTransaction(TransactionRequest req) { ... }

private void accountServiceFallback(TransactionRequest req, Exception ex) {
    throw new ServiceUnavailableException("account service unavailable, please retry later");
}
```

**Graceful degradation:**
- `POST /events` → `503 Service Unavailable` with retryable error body
- `GET /events/{id}` and `GET /events?account=...` → still work (Gateway-local H2 data)
- Balance queries → `503` with message indicating Account Service is unreachable

---

## Distributed Tracing

Spring Boot 3 + Micrometer Tracing handles this automatically:
- A `traceId` is generated on every inbound Gateway request.
- `RestClient` propagates it via the `traceparent` W3C header to Account Service.
- Both services log `traceId` and `spanId` in every log line via MDC — no manual wiring required.

```yaml
management:
  tracing:
    sampling:
      probability: 1.0   # trace every request
```

---

## Observability

### Structured Logging (JSON)
Add `logstash-logback-encoder` and configure `logback-spring.xml`:

Every log line includes: `timestamp`, `level`, `service`, `traceId`, `spanId`, `message`.

### Health Checks
`GET /actuator/health` on both services returns:
- DB connectivity status
- Circuit breaker state (Gateway only)
- Overall service status: `UP` / `DOWN`

```yaml
management:
  endpoints:
    web:
      exposure:
        include: health, metrics, info
  endpoint:
    health:
      show-details: always
```

### Metrics
Micrometer auto-exposes via `/actuator/metrics`:
- `http.server.requests` — request count + latency per endpoint
- `resilience4j.circuitbreaker.calls` — call outcomes per state
- `resilience4j.circuitbreaker.state` — current circuit state

---

## Project Structure

```
event-ledger/
├── docker-compose.yml
├── README.md
├── event-gateway/
│   ├── Dockerfile
│   ├── pom.xml
│   └── src/
│       ├── main/java/com/eventledger/gateway/
│       │   ├── GatewayApplication.java
│       │   ├── config/
│       │   │   ├── ResilienceConfig.java
│       │   │   └── RestClientConfig.java
│       │   ├── controller/
│       │   │   └── EventController.java
│       │   ├── service/
│       │   │   ├── EventService.java
│       │   │   └── AccountServiceClient.java
│       │   ├── model/
│       │   │   ├── Event.java              (JPA entity)
│       │   │   ├── EventRequest.java       (request DTO + @Valid)
│       │   │   └── TransactionRequest.java (outbound DTO)
│       │   └── repository/
│       │       └── EventRepository.java
│       ├── main/resources/
│       │   ├── application.yml
│       │   └── logback-spring.xml
│       └── test/java/com/eventledger/gateway/
│           ├── EventIdempotencyTest.java
│           ├── EventOrderingTest.java
│           ├── EventValidationTest.java
│           ├── CircuitBreakerTest.java
│           └── TracesPropagationTest.java
└── account-service/
    ├── Dockerfile
    ├── pom.xml
    └── src/
        ├── main/java/com/eventledger/account/
        │   ├── AccountApplication.java
        │   ├── controller/
        │   │   └── AccountController.java
        │   ├── service/
        │   │   └── AccountService.java
        │   ├── model/
        │   │   ├── Account.java            (JPA entity)
        │   │   ├── Transaction.java        (JPA entity)
        │   │   └── TransactionRequest.java (request DTO)
        │   └── repository/
        │       ├── AccountRepository.java
        │       └── TransactionRepository.java
        ├── main/resources/
        │   ├── application.yml
        │   └── logback-spring.xml
        └── test/java/com/eventledger/account/
            └── BalanceTest.java
```

---

## Docker Compose

```yaml
services:
  event-gateway:
    build: ./event-gateway
    ports:
      - "8080:8080"
    environment:
      ACCOUNT_SERVICE_URL: http://account-service:8081
    depends_on:
      - account-service

  account-service:
    build: ./account-service
    ports:
      - "8081:8081"
```

No shared volumes — each service has its own in-memory H2 database.

---

## Test Coverage

| Test | Type | Tool |
|---|---|---|
| Idempotency: duplicate `eventId` returns 200, balance unchanged | Unit/Integration | MockMvc + `@SpringBootTest` |
| Out-of-order: events listed by `eventTimestamp` not `receivedAt` | Integration | `@SpringBootTest` |
| Balance: SUM(CREDIT) − SUM(DEBIT) correct for mixed events | Integration | `@SpringBootTest` |
| Validation: missing fields / bad amount / unknown type → 400 | Unit | `@WebMvcTest` + MockMvc |
| Circuit breaker: 3 Account Service failures → 503 on 4th call | Integration | WireMock |
| Graceful degradation: GET /events still works when circuit open | Integration | WireMock |
| Trace propagation: `traceparent` header present in Account Service requests | Integration | WireMock request capture |
| Full flow: POST event → Account Service applies transaction | Integration | `@SpringBootTest(webEnvironment=RANDOM_PORT)` |

Run all tests:
```bash
mvn test
```

---

## Bonus (if time permits)

- Prometheus endpoint: add `micrometer-registry-prometheus`, expose `/actuator/prometheus`
- Jaeger trace visualization: add OTel Collector + Jaeger to `docker-compose.yml`
- Retry with exponential backoff + jitter on `RestClient` (complement to circuit breaker)
- Rate limiting on Gateway via `resilience4j-ratelimiter`
