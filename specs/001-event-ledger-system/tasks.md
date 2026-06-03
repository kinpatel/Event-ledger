# Tasks: Event Ledger System

**Input**: Design documents from `specs/001-event-ledger-system/`

**Prerequisites**: plan.md, spec.md, data-model.md, contracts/, research.md

**Commit strategy**: Each phase = one `git commit`. Commit only when the phase is fully working and its tests pass. See `quickstart.md` for smoke test commands.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: Can run in parallel (different files, no shared dependencies)
- **[Story]**: Maps to user story in spec.md (US1–US5)
- Paths are relative to repo root

---

## Phase 1: Setup — Scaffold Both Services

**Goal**: Both services start cleanly, `GET /actuator/health` returns `UP`, H2 in-memory database is wired, JSON logging is configured, and global error handling is in place.

**Independent Test**: Run `mvn spring-boot:run` in each service directory. `curl http://localhost:8080/actuator/health` and `curl http://localhost:8081/actuator/health` both return `{"status":"UP"}`.

- [x] T001 Initialize event-gateway Maven project: `event-gateway/pom.xml` with spring-boot-starter-web, data-jpa, actuator, validation, h2, resilience4j, micrometer-tracing-bridge-otel, logstash-logback-encoder
- [x] T002 [P] Initialize account-service Maven project: `account-service/pom.xml` with spring-boot-starter-web, data-jpa, actuator, validation, h2, logstash-logback-encoder
- [x] T003 Create `event-gateway/src/main/java/com/eventledger/gateway/GatewayApplication.java` with `@SpringBootApplication` and virtual threads enabled
- [x] T004 [P] Create `account-service/src/main/java/com/eventledger/account/AccountApplication.java` with `@SpringBootApplication` and virtual threads enabled
- [x] T005 Configure `event-gateway/src/main/resources/application.yml`: port 8080, H2 in-memory datasource, JPA DDL auto-create, Actuator health endpoint, virtual threads
- [x] T006 [P] Configure `account-service/src/main/resources/application.yml`: port 8081, H2 in-memory datasource, JPA DDL auto-create, Actuator health endpoint, virtual threads
- [x] T007 Configure JSON structured logging in `event-gateway/src/main/resources/logback-spring.xml` using logstash-logback-encoder (fields: timestamp, level, service=event-gateway, traceId, spanId, message)
- [x] T008 [P] Configure JSON structured logging in `account-service/src/main/resources/logback-spring.xml` (fields: timestamp, level, service=account-service, traceId, spanId, message)
- [x] T009 Create global exception handler `event-gateway/src/main/java/com/eventledger/gateway/controller/GlobalExceptionHandler.java` returning structured `{"error":"...","details":{}}` on `MethodArgumentNotValidException` and unhandled exceptions
- [x] T010 [P] Create global exception handler `account-service/src/main/java/com/eventledger/account/controller/GlobalExceptionHandler.java`

**⚑ Commit checkpoint**: `feat: scaffold both Maven projects with Spring Boot and H2`
Both services compile, start, and return `UP` on `/actuator/health`. JSON log lines visible on startup.

---

## Phase 2: US1 + US2 — Core Write Path (Event Submission + Idempotency)

**Goal**: `POST /events` on the Gateway validates the payload, rejects invalid events with `400`, applies new events end-to-end (Gateway → Account Service → `201`), and returns `200` on duplicate `eventId` without touching the Account Service.

**User Stories**: [US1] Submit Transaction Event (P1) + [US2] Idempotent Event Submission (P1)

**Independent Test**:
- `POST /events` with a bad payload → `400`
- `POST /events` with valid CREDIT → `201`, Account Service balance increases
- `POST /events` same `eventId` again → `200`, balance unchanged
- `EventValidationTest`, `EventIdempotencyTest`, and `IntegrationTest` all pass

### Account Service — apply endpoint (needed before Gateway wires up)

- [x] T011 [US1] Create `account-service/.../model/Account.java` JPA entity (account_id PK, created_at)
- [x] T012 [P] [US1] Create `account-service/.../model/Transaction.java` JPA entity (id PK auto, account_id FK, event_id UNIQUE, type enum, amount, event_timestamp)
- [x] T013 [P] [US1] Create `account-service/.../model/TransactionRequest.java` DTO (eventId, type, amount, eventTimestamp)
- [x] T014 Create `account-service/.../repository/AccountRepository.java` extending JpaRepository
- [x] T015 [P] Create `account-service/.../repository/TransactionRepository.java` extending JpaRepository with `existsByEventId(String eventId)`
- [x] T016 [US1] Implement `account-service/.../service/AccountService.java`: `applyTransaction(accountId, request)` — upsert account, check duplicate eventId, insert transaction; return status `applied` or `already_applied`
- [x] T017 [US1] Implement `account-service/.../controller/AccountController.java`: `POST /accounts/{accountId}/transactions` calling AccountService, return `201` or `200`

### Event Gateway — Event entity + request DTO

- [x] T018 [P] [US1] Create `event-gateway/.../model/EventStatus.java` enum (PENDING, APPLIED, FAILED)
- [x] T019 [P] [US1] Create `event-gateway/.../model/Event.java` JPA entity (event_id PK, account_id, type enum, amount, currency, event_timestamp, metadata TEXT, received_at, status enum)
- [x] T020 [P] [US1] Create `event-gateway/.../model/EventRequest.java` DTO with `@NotBlank`, `@NotNull`, `@Positive`, `@Pattern` Bean Validation annotations on all required fields
- [x] T021 [P] [US1] Create `event-gateway/.../model/TransactionRequest.java` outbound DTO (eventId, type, amount, eventTimestamp)
- [x] T022 [US1] Create `event-gateway/.../repository/EventRepository.java` with `findByEventId(String id)` and `findByAccountIdOrderByEventTimestampAsc(String accountId)`

### Event Gateway — service + controller

- [x] T023 [US1] Implement `event-gateway/.../config/RestClientConfig.java`: configure `RestClient` bean pointing to `${account.service.url:http://localhost:8081}`
- [x] T024 [US1] Implement `event-gateway/.../service/AccountServiceClient.java`: `applyTransaction(TransactionRequest)` using RestClient; throws `ServiceUnavailableException` on failure (no circuit breaker wiring yet — plain HTTP call)
- [x] T025 [US1] [US2] Implement `event-gateway/.../service/EventService.java`: `processEvent(EventRequest)` — check duplicate eventId (return existing event if duplicate), insert event (PENDING), call AccountServiceClient, update status to APPLIED/FAILED
- [x] T026 [US1] [US2] Implement `event-gateway/.../controller/EventController.java`: `POST /events` calling EventService; return `201` for new events, `200` for duplicates
- [x] T027 [US1] Create `event-gateway/src/main/java/com/eventledger/gateway/exception/ServiceUnavailableException.java` mapped to `503` in GlobalExceptionHandler

### Tests for this slice

- [x] T028 [US1] Write `event-gateway/src/test/.../EventValidationTest.java` (`@WebMvcTest`): assert `400` for missing eventId, missing accountId, amount=0, amount negative, unknown type, invalid timestamp
- [x] T029 [US2] Write `event-gateway/src/test/.../EventIdempotencyTest.java` (`@SpringBootTest`): submit same eventId twice, assert second call returns `200` with original event, account balance unchanged
- [x] T030 [US1] Write `event-gateway/src/test/.../IntegrationTest.java` (`@SpringBootTest(webEnvironment=RANDOM_PORT)`): POST valid event → assert `201`, verify Account Service received the transaction (stub or real call with embedded Account Service)

**⚑ Commit checkpoint**: `feat: add event submission with idempotency (full write path)`
POST /events validates, persists, forwards to Account Service, enforces idempotency. All three tests pass.

---

## Phase 3: US3 — Query Events and Account Balance

**Goal**: `GET /events/{id}`, `GET /events?account=`, `GET /accounts/{accountId}/balance`, and `GET /accounts/{accountId}` all work correctly. Events are sorted by `eventTimestamp` (business time), not arrival time. Balance is always the correct aggregate.

**User Story**: [US3] Query Events and Account Balance (P2)

**Independent Test**:
- Submit events out of arrival order → `GET /events?account=` returns them sorted by `eventTimestamp`
- Mixed CREDIT/DEBIT events → `GET /accounts/{id}/balance` returns `SUM(CREDIT) − SUM(DEBIT)`
- `GET /events/{id}` returns `404` for unknown ID
- `EventOrderingTest` and `BalanceTest` pass

### Event Gateway — read endpoints

- [x] T031 [US3] Add `GET /events/{id}` to `event-gateway/.../controller/EventController.java`: return `200` with event or `404` if not found (uses existing `findByEventId`)
- [x] T032 [US3] Add `GET /events?account={accountId}` to EventController: return sorted list using `findByAccountIdOrderByEventTimestampAsc`; return `400` if `account` param missing

### Account Service — balance + account details

- [x] T033 [US3] Add `getBalance(accountId)` to `account-service/.../service/AccountService.java`: aggregate query `SUM(amount) WHERE type=CREDIT minus SUM(amount) WHERE type=DEBIT`; throw `AccountNotFoundException` if no transactions found
- [x] T034 [US3] Add `getAccountDetails(accountId)` to AccountService: return account + transactions sorted by `event_timestamp ASC`
- [x] T035 [US3] Add `GET /accounts/{accountId}/balance` to `account-service/.../controller/AccountController.java`: return `{"accountId","balance","currency"}` or `404`
- [x] T036 [US3] Add `GET /accounts/{accountId}` to AccountController: return account details with transaction list or `404`
- [x] T037 [US3] Create `account-service/.../exception/AccountNotFoundException.java` mapped to `404` in GlobalExceptionHandler
- [x] T038 [P] [US3] Add `findByAccountIdOrderByEventTimestampAsc(String accountId)` query to `account-service/.../repository/TransactionRepository.java`
- [x] T039 [P] [US3] Add aggregate balance query to `TransactionRepository.java`: `@Query("SELECT COALESCE(SUM(...) - SUM(...), 0) FROM Transaction WHERE accountId = :accountId")`

### Tests for this slice

- [x] T040 [US3] Write `event-gateway/src/test/.../EventOrderingTest.java` (`@SpringBootTest`): submit 3 events with out-of-order timestamps, assert `GET /events?account=` returns them sorted by `eventTimestamp ASC`
- [x] T041 [US3] Write `account-service/src/test/.../BalanceTest.java` (`@SpringBootTest`): apply mixed CREDITs and DEBITs in non-chronological order, assert balance = SUM(CREDIT) − SUM(DEBIT)

**⚑ Commit checkpoint**: `feat: add event query and balance read endpoints`
All read endpoints work. Events ordered by business time. Balance always correct. Both tests pass.

---

## Phase 3.5: FR-015 — Isolated Unit Tests

**Goal**: Each service and client layer has fast, isolated unit tests (no Spring context) using Mockito mocks. All five test classes pass with `mvn test`.

**Spec requirement**: FR-015 — isolated unit tests for service, controller, and client layers.

**Independent Test**: All five unit test classes compile and pass. No `@SpringBootTest` annotations in this phase — pure JUnit 5 + Mockito.

- [x] T042 [P] Write `event-gateway/src/test/.../EventServiceTest.java`: mock `EventRepository` + `AccountServiceClient`; test (a) duplicate eventId returns existing event without calling AccountServiceClient, (b) new event is saved as APPLIED after successful AccountServiceClient call, (c) `ServiceUnavailableException` from AccountServiceClient propagates correctly
- [x] T043 [P] Write `account-service/src/test/.../AccountServiceTest.java`: mock `AccountRepository` + `TransactionRepository`; test (a) `applyTransaction` returns `already_applied` when `existsByEventId` is true, (b) new transaction is saved and `applied` is returned, (c) `getBalance` throws `AccountNotFoundException` for unknown account, (d) `getBalance` returns computed value from repository
- [x] T044 [P] Write `event-gateway/src/test/.../AccountServiceClientTest.java`: mock `RestClient` call chain; test (a) successful call completes without exception, (b) `RestClientException` is caught and rethrown as `ServiceUnavailableException`
- [x] T045 [P] Write `event-gateway/src/test/.../EventControllerUnitTest.java` (`@WebMvcTest(EventController.class)`): mock `EventService`; test (a) successful new event → `201` with event body, (b) duplicate event → `200` with event body, (c) `ServiceUnavailableException` from service → `503`
- [x] T046 [P] Write `account-service/src/test/.../AccountControllerTest.java` (`@WebMvcTest(AccountController.class)`): mock `AccountService`; test (a) `POST /accounts/{id}/transactions` → `201` for new, `200` for duplicate, (b) `GET /accounts/{id}/balance` → `200` with balance body, (c) `GET /accounts/{id}/balance` → `404` when `AccountNotFoundException` thrown

**⚑ Commit checkpoint**: `test: add isolated unit tests for service, controller, and client layers`
All 5 unit test classes pass. `mvn test` green in both services.

---

## Phase 4: US4 — Circuit Breaker and Graceful Degradation

**Goal**: When the Account Service fails repeatedly, `POST /events` returns `503` (not `500`, not a hang). `GET /events/{id}` and `GET /events?account=` continue to return data. Circuit self-heals when Account Service recovers.

**User Story**: [US4] Graceful Degradation (P2)

**Independent Test**:
- Simulate 3 consecutive Account Service failures → 4th `POST /events` returns `503`
- While circuit is open, `GET /events/{id}` still returns the event → `200`
- `CircuitBreakerTest` using WireMock passes

- [x] T047 [US4] Add Resilience4j circuit breaker config to `event-gateway/src/main/resources/application.yml`: slidingWindowSize=5, failureRateThreshold=60, waitDurationInOpenState=30s, permittedCallsInHalfOpen=2, registerHealthIndicator=true
- [x] T048 [US4] Create `event-gateway/.../config/ResilienceConfig.java` if any programmatic CB config is needed; otherwise handled by application.yml
- [x] T049 [US4] Annotate `AccountServiceClient.applyTransaction()` in `event-gateway/.../service/AccountServiceClient.java` with `@CircuitBreaker(name="accountService", fallbackMethod="fallback")`; implement `fallback()` method throwing `ServiceUnavailableException`
- [x] T050 [US4] Update Actuator health config in `event-gateway/src/main/resources/application.yml` to expose circuit breaker health indicator under `/actuator/health`
- [x] T051 [US4] Write `event-gateway/src/test/.../CircuitBreakerTest.java` using WireMock: stub Account Service to fail 3 times → assert 4th `POST /events` returns `503`; then assert `GET /events/{id}` still returns `200`; verify circuit breaker state in `/actuator/health`
- [x] T052 [P] [US4] Write `event-gateway/src/test/.../AccountServiceClientFallbackTest.java` (no Spring context, pure Mockito): instantiate `AccountServiceClient` directly; test (a) fallback method throws `ServiceUnavailableException` with the correct message, (b) `HttpServerErrorException` and `ResourceAccessException` both trigger the fallback path

**⚑ Commit checkpoint**: `feat: add circuit breaker with graceful degradation`
Circuit opens after threshold failures. POST returns 503. GET still works. Both CB tests pass.

---

## Phase 5: US5 — Distributed Tracing and Observability

**Goal**: Every log line on both services includes `traceId`. A single client request produces matching `traceId` in both Gateway and Account Service logs. Health checks report DB connectivity and circuit breaker state. Metrics available at `/actuator/metrics`.

**User Story**: [US5] Observability and Health Monitoring (P3)

**Independent Test**:
- Submit an event; inspect Gateway logs and Account Service logs — same `traceId` appears in both
- `GET /actuator/health` returns DB status + circuit breaker state on Gateway
- `GET /actuator/metrics/http.server.requests` returns data
- `TracesPropagationTest` using WireMock passes

- [ ] T053 [US5] Add Micrometer Tracing sampling config to `event-gateway/src/main/resources/application.yml`: `management.tracing.sampling.probability=1.0`
- [ ] T054 [US5] Ensure `RestClientConfig.java` in event-gateway uses Micrometer-instrumented `RestClient` so `traceparent` header is auto-propagated on outbound calls (Micrometer's `ObservationRestClientCustomizer` handles this automatically — verify it is on the classpath)
- [ ] T055 [US5] Update `event-gateway/src/main/resources/logback-spring.xml` to include `traceId` and `spanId` from MDC in every JSON log line
- [ ] T056 [P] [US5] Update `account-service/src/main/resources/logback-spring.xml` to include `traceId` and `spanId` from MDC in every JSON log line
- [ ] T057 [US5] Update Actuator config in both `application.yml` files: expose `health`, `metrics`, `info` endpoints; set `show-details: always` on health
- [ ] T058 [US5] Write `event-gateway/src/test/.../TracesPropagationTest.java` using WireMock: capture the request the Gateway makes to the stubbed Account Service and assert the `traceparent` header is present and non-empty

**⚑ Commit checkpoint**: `feat: add distributed tracing with Micrometer and structured logging`
Trace IDs appear in all log lines. traceparent propagated to Account Service. Health shows details. Test passes.

---

## Phase 6: Polish — Docker, README

**Goal**: System deployable via `docker-compose up --build`. README covers architecture, setup, test instructions, and resiliency rationale.

- [ ] T059 Write `event-gateway/Dockerfile`: multi-stage build (Maven build stage + slim JRE runtime stage), expose port 8080
- [ ] T060 [P] Write `account-service/Dockerfile`: same pattern, expose port 8081
- [ ] T061 Write `docker-compose.yml` at repo root: `event-gateway` (port 8080) depends on `account-service` (port 8081); pass `ACCOUNT_SERVICE_URL=http://account-service:8081` env var to Gateway; no shared volumes
- [ ] T062 Write `README.md` at repo root covering: architecture diagram (two services + interaction), prerequisites, Docker Compose startup, manual startup (two terminals), how to run tests (`mvn test`), resiliency pattern choice and rationale (circuit breaker vs. retry)
- [ ] T063 Run smoke test sequence from `specs/001-event-ledger-system/quickstart.md` against Docker Compose and verify all curl commands return expected status codes

**⚑ Commit checkpoint**: `feat: add Docker Compose and Dockerfiles` then `docs: add README`

---

## Dependencies & Execution Order

### Phase Dependencies

```
Phase 1 (Setup)
    └─▶ Phase 2 (Write Path — US1+US2)
            └─▶ Phase 3 (Read Path — US3)
            └─▶ Phase 3.5 (Unit Tests — FR-015)  ← can run in parallel with Phase 3
            └─▶ Phase 4 (Circuit Breaker — US4)  ← requires AccountServiceClient to exist
            └─▶ Phase 5 (Tracing — US5)           ← requires RestClient config to exist
Phase 3, 3.5, 4, and 5 can all run in parallel after Phase 2.
Phase 6 (Polish) after all functional phases.
```

### Parallel Opportunities Within Phases

**Phase 1**: T002, T004, T006, T008, T010 all target separate files — start immediately in parallel.

**Phase 2**: Account Service tasks (T011–T017) and Gateway entity tasks (T018–T022) have no shared files — run in parallel. Wire them together in T023–T027.

**Phase 3**: Gateway read endpoints (T031–T032) and Account Service read endpoints (T033–T039) are independent — run in parallel.

**Phase 3.5**: All five unit test tasks (T042–T046) target separate files — run all in parallel.

**Phase 4 + Phase 5**: Entirely independent of each other — run in parallel after Phase 2.

---

## Implementation Strategy

### MVP (Phase 1 + Phase 2 only)

After two phases you have a fully functional financial event ingestion system:
- Both services running
- POST /events validates, persists, applies to account, enforces idempotency
- Tests cover validation, idempotency, and full integration

### Incremental additions

- **+ Phase 3**: Adds all read capabilities (events + balances)
- **+ Phase 3.5**: Adds isolated unit tests for all service/controller/client layers (FR-015)
- **+ Phase 4**: Makes the system production-resilient
- **+ Phase 5**: Makes the system observable and debuggable
- **+ Phase 6**: Makes the system deployable and documented

### Notes

- `[P]` tasks operate on separate files with no incomplete shared dependencies — safe to start in parallel
- Each `⚑ Commit checkpoint` corresponds to one `git commit` with a working, tested system state
- Phase 3.5 tasks are all `[P]` — write all five test files in parallel, then run `mvn test` once
- Account Service has no Resilience4j dependency — keep pom.xml lean
- The `traceparent` header propagation in Phase 5 is automatic via Micrometer's `RestClient` instrumentation — no manual header injection needed
