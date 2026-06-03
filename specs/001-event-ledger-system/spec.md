# Feature Specification: Event Ledger System

**Feature Branch**: `001-event-ledger-system`

**Created**: 2026-06-02

**Status**: Draft

**Input**: Build an Event Ledger system composed of two microservices that process financial transaction events with idempotency, out-of-order handling, distributed tracing, observability, and resiliency.

## Clarifications

### Session 2026-06-02

- Q: What scope of isolated unit tests (Mockito, no Spring context) should be added beyond the existing integration tests? → A: Full isolation — unit tests for service, controller, and client layers using mocks only.
- Q: How should trace ID be propagated from the Gateway to the Account Service? → A: Manual `X-Trace-Id` header — read MDC `traceId` (populated by Micrometer Tracing) in a RestClient interceptor and set it as an outbound HTTP header.
- Q: What log verbosity is required in the service layer? → A: Verbose — log entry and exit of every service method with relevant parameters (event ID, account ID, type, status) at INFO level; WARN for degraded paths; ERROR for failures.
- Q: Which health endpoint path should both services expose? → A: `/actuator/health` (Spring Boot Actuator) — the spec reference to `GET /health` is corrected to `GET /actuator/health` throughout.
- Q: What constitutes "at least one custom metric" per FR-012? → A: A custom Micrometer counter `events.processed` in `EventService`, tagged by `type` (CREDIT/DEBIT) and `status` (applied/duplicate/failed).

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Submit Transaction Event (Priority: P1)

An upstream financial system submits a transaction event (CREDIT or DEBIT) to the Event Gateway. The system validates the payload, stores the event, and applies it to the target account's balance.

**Why this priority**: This is the core write path of the entire system. Without reliable event ingestion, nothing else functions.

**Independent Test**: Can be fully tested by POSTing a valid transaction payload to `/events` and verifying a `201 Created` response, the event is persisted, and the account balance reflects the transaction.

**Acceptance Scenarios**:

1. **Given** a valid CREDIT event payload with all required fields, **When** `POST /events` is called, **Then** the system returns `201 Created` with the stored event and the account's balance increases by the transaction amount.
2. **Given** a valid DEBIT event payload, **When** `POST /events` is called, **Then** the system returns `201 Created` and the account's balance decreases by the transaction amount.
3. **Given** an event with a missing required field (e.g., no `amount`), **When** `POST /events` is called, **Then** the system returns `400 Bad Request` with a descriptive error message.
4. **Given** an event with `amount` of zero or a negative value, **When** `POST /events` is called, **Then** the system returns `400 Bad Request`.
5. **Given** an event with an unknown `type` (not `CREDIT` or `DEBIT`), **When** `POST /events` is called, **Then** the system returns `400 Bad Request`.
6. **Given** an event with a malformed `eventTimestamp`, **When** `POST /events` is called, **Then** the system returns `400 Bad Request`.

---

### User Story 2 - Idempotent Event Submission (Priority: P1)

An upstream system that retries or duplicates event submissions must not cause duplicate accounting. Submitting the same event more than once must be a safe, no-op operation.

**Why this priority**: Financial systems must be exactly-once in effect. Duplicate events causing balance corruption is a critical correctness failure.

**Independent Test**: Can be tested by submitting the same `eventId` twice and verifying the second call returns `200 OK` with the original event, the account balance is unchanged, and no duplicate record exists.

**Acceptance Scenarios**:

1. **Given** an event that was previously submitted successfully, **When** `POST /events` is called again with the identical `eventId`, **Then** the system returns `200 OK` with the original stored event, no new event record is created, and the account balance remains unchanged.
2. **Given** a duplicate event submission, **When** the Gateway processes it, **Then** the Account Service is not called — the duplicate is resolved entirely at the Gateway level.

---

### User Story 3 - Query Events and Account Balance (Priority: P2)

An operator or client application retrieves event history for an account or looks up the current balance. Events must be returned in chronological order by when the event occurred (not when it arrived), regardless of arrival order.

**Why this priority**: Accurate query and reporting capabilities are essential for auditing and account management, but read operations are less critical than the write path.

**Independent Test**: Can be tested by submitting events out of arrival order and verifying `GET /events?account=...` returns them sorted by `eventTimestamp`, and `GET /accounts/{accountId}/balance` returns the correct computed balance.

**Acceptance Scenarios**:

1. **Given** multiple events for the same account submitted in non-chronological order, **When** `GET /events?account={accountId}` is called, **Then** events are returned sorted ascending by `eventTimestamp`, not by arrival time.
2. **Given** a known set of CREDIT and DEBIT events for an account, **When** `GET /accounts/{accountId}/balance` is called, **Then** the balance equals the sum of all CREDITs minus the sum of all DEBITs.
3. **Given** a valid `eventId`, **When** `GET /events/{id}` is called, **Then** the full event record is returned with `200 OK`.
4. **Given** an `eventId` that does not exist, **When** `GET /events/{id}` is called, **Then** the system returns `404 Not Found`.

---

### User Story 4 - Graceful Degradation When Account Service Is Unavailable (Priority: P2)

When the Account Service is unavailable or repeatedly failing, the Gateway must not hang indefinitely, must protect its own resources, and must keep read operations functional while clearly signaling write failures.

**Why this priority**: Partial availability is better than total outage. Read operations represent a significant portion of traffic and must remain unaffected by downstream failures.

**Independent Test**: Can be tested by simulating Account Service failures and verifying: `POST /events` returns `503`, `GET /events/{id}` and `GET /events?account=...` still return correct data, and balance queries return a clear `503` error.

**Acceptance Scenarios**:

1. **Given** the Account Service has failed repeatedly, **When** `POST /events` is called, **Then** the Gateway returns `503 Service Unavailable` with a retryable error message rather than hanging or returning `500`.
2. **Given** the Account Service is down, **When** `GET /events/{id}` or `GET /events?account=...` is called, **Then** the Gateway returns the event data successfully (these depend only on the Gateway's local storage).
3. **Given** the Account Service is unreachable, **When** `GET /accounts/{accountId}/balance` is called, **Then** the system returns `503` with a clear message indicating the Account Service is unreachable.
4. **Given** the circuit breaker has tripped due to failures, **When** the Account Service recovers, **Then** the circuit breaker self-heals and subsequent `POST /events` calls succeed again.

---

### User Story 5 - Observability and Health Monitoring (Priority: P3)

Operators need structured logs, health endpoints, and metrics to monitor both services in production. Each request should produce a traceable path across both services for debugging.

**Why this priority**: Important for production readiness and debugging but does not affect functional correctness.

**Independent Test**: Can be tested by verifying `GET /actuator/health` returns structured status on both services, log output is JSON-formatted with trace IDs, and trace IDs propagate from Gateway to Account Service in request logs.

**Acceptance Scenarios**:

1. **Given** either service is running, **When** `GET /actuator/health` is called, **Then** it returns the service status, database connectivity status, and (for Gateway) circuit breaker state.
2. **Given** a client submits an event, **When** the Gateway calls the Account Service, **Then** both services log the same trace ID, allowing the full request path to be traced across both services.
3. **Given** the system processes requests, **When** logs are examined, **Then** every log line includes: timestamp, log level, service name, and trace ID in structured JSON format.
4. **Given** the system is running, **When** the metrics endpoint is queried, **Then** at minimum request counts and error rates are available per endpoint.

---

### Edge Cases

- What happens when an account receives its very first transaction (account does not yet exist)?
- How does the system handle concurrent duplicate submissions of the same `eventId`?
- What is the behavior when `amount` is an extremely large number?
- What happens when `eventTimestamp` is far in the future or far in the past?
- How does the Gateway behave when Account Service returns a non-`2xx` response (not a network failure)?

## Requirements *(mandatory)*

### Functional Requirements

- **FR-001**: The system MUST expose a public-facing Event Gateway API and an internal Account Service as two independently runnable processes, each with its own isolated data store.
- **FR-002**: The Event Gateway MUST accept `POST /events` with a transaction payload containing `eventId`, `accountId`, `type` (CREDIT or DEBIT), `amount` (> 0), `currency`, `eventTimestamp` (ISO 8601), and optional `metadata`.
- **FR-003**: The Event Gateway MUST reject invalid events with `400 Bad Request` and descriptive error messages for: missing required fields, amount ≤ 0, unknown event type, and invalid timestamp format.
- **FR-004**: The Event Gateway MUST enforce idempotency: a duplicate `eventId` submission MUST return `200 OK` with the original event and MUST NOT create a new event record or alter the account balance.
- **FR-005**: The Account Service MUST compute account balance as the sum of all CREDIT amounts minus the sum of all DEBIT amounts, regardless of the order events arrived.
- **FR-006**: The Event Gateway MUST return events for an account sorted ascending by `eventTimestamp` (business time), not by arrival time.
- **FR-007**: The Event Gateway MUST implement at least one resiliency pattern (circuit breaker, bulkhead, or timeout with retry) on its calls to the Account Service.
- **FR-008**: When the Account Service is unavailable and the resiliency pattern has engaged, `POST /events` MUST return `503 Service Unavailable`; `GET /events/{id}` and `GET /events?account=...` MUST continue to function normally.
- **FR-009**: Both services MUST expose `GET /actuator/health` returning service status and database connectivity; the Gateway health check MUST also report circuit breaker state.
- **FR-010**: Both services MUST emit structured (JSON) logs that include a trace ID, timestamp, log level, and service name on every log line. Every service method entry and exit MUST be logged at INFO level with relevant parameters (event ID, account ID, type, status); degraded paths at WARN; failures at ERROR.
- **FR-011**: A trace ID generated at the Gateway MUST be propagated to the Account Service on each call via an `X-Trace-Id` HTTP header (read from Micrometer Tracing MDC in a RestClient interceptor), creating a traceable path across both services.
- **FR-012**: `EventService` MUST increment a custom Micrometer counter named `events.processed` tagged by `type` (CREDIT/DEBIT) and `status` (applied/duplicate/failed) on every processed event. The counter MUST be accessible via `/actuator/metrics/events.processed`.
- **FR-013**: The system MUST be startable via Docker Compose or documented manual steps.
- **FR-014**: Automated tests MUST cover: idempotency, out-of-order events, balance correctness, input validation, resiliency behavior (circuit breaker), graceful degradation, trace propagation, and at least one full Gateway → Account Service integration flow.
- **FR-015**: In addition to integration tests, isolated unit tests (no Spring context, mocked dependencies) MUST be provided for: (a) `EventService` — processEvent idempotency check and status transitions, (b) `AccountService` — applyTransaction duplicate detection and balance computation, (c) `AccountServiceClient` — error handling and `ServiceUnavailableException` propagation, (d) `EventController` — request routing and HTTP status mapping, (e) `AccountController` — request routing and HTTP status mapping.

### Key Entities

- **Event**: A financial transaction event submitted by upstream systems. Has a unique `eventId`, associated `accountId`, `type` (CREDIT/DEBIT), `amount`, `currency`, `eventTimestamp` (business time), optional `metadata`, server `receivedAt` timestamp, and processing `status` (PENDING, APPLIED, FAILED).
- **Account**: An account that aggregates transactions. Created automatically on first transaction. Identified by `accountId`.
- **Transaction**: A ledger entry in the Account Service representing an applied financial event. Linked to an `account` and uniquely identified by `eventId` to enforce idempotency at the Account Service level.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: All automated test categories pass on every run: integration tests (idempotency, ordering, balance, validation, circuit breaker, graceful degradation, trace propagation, full integration) AND isolated unit tests for service, controller, and client layers.
- **SC-002**: Submitting the same event ID two or more times results in exactly one event record and an unchanged account balance — zero tolerance for duplicate accounting.
- **SC-003**: Events listed for an account are always sorted by `eventTimestamp` regardless of the order they were received.
- **SC-004**: Account balance is always correct regardless of the order events arrived.
- **SC-005**: When the Account Service is down, `GET /events/{id}` and `GET /events?account=...` remain available and return correct data 100% of the time.
- **SC-006**: A single client request produces at least one log line in both services sharing the same trace ID, enabling full end-to-end trace reconstruction.
- **SC-007**: Both services report health status (UP/DOWN) with database connectivity at `GET /actuator/health`.
- **SC-008**: The system starts successfully with a single command (Docker Compose or equivalent) and is ready to receive requests within a reasonable startup window.

## Assumptions

- Each service maintains its own isolated in-memory/embedded database; no shared storage between the Gateway and Account Service.
- The Account Service is not exposed to external clients — all external traffic enters through the Event Gateway.
- Accounts are created automatically on first transaction; there is no separate account creation flow.
- `currency` is stored as provided but no currency conversion logic is required; balance is computed as a simple numeric aggregate.
- Events with `eventTimestamp` in the future or distant past are accepted — the system does not apply business-time validation on the timestamp value beyond ISO 8601 format correctness.
- The system does not need to handle authentication or authorization of incoming requests (not in scope for this take-home assessment).
- The Docker Compose setup uses in-memory databases; data does not persist across container restarts, which is acceptable for this assessment.
- The tech stack (Java 21, Spring Boot 3.x, H2, Resilience4j, Micrometer Tracing, Docker) is decided and documented in `docs/technical-requirements.md`.
