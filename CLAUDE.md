# CLAUDE.md

Guidance for Claude Code (and any human contributor) working in this repository. Read this file fully at the start of every session. When this file and `docs/design.md` disagree, **stop and ask**; then fix whichever is wrong in the same PR.

---

## 1. What this project is

**Flash Sale Engine**: Spring Boot microservices that let thousands of buyers compete for a few hundred items at the same second, sell each item exactly once, never oversell, and let anyone watch it live in a browser.

- It is a **portfolio project** built by Alaz to show system design and enterprise Java skills to recruiters and interviewers.
- Every part must be **demoable** (one public URL, one button) and **explainable** (Alaz must be able to defend every line in an interview).
- The full design is in **`docs/design.md`**. Decisions and their reasons are in **`docs/adr/`**. Read the relevant sections before changing anything in that area.

**Current phase:** Phase 1 (The core sale path). *Update this line when a phase is completed.*
**Next PR:** P1-3b, the race tests and Redis failures of P1-3 (see `docs/design.md` §17).

---

## 2. Tech stack (pinned)

| Area | Choice |
|---|---|
| Language | Java 25 (LTS), Temurin |
| Framework | Spring Boot 4.2.x, Spring MVC, virtual threads on |
| Cloud libs | Spring Cloud 2026.0.x (Gateway Server Web MVC) |
| Build | Maven multi-module with the Maven Wrapper (`./mvnw`) |
| Stock, queue, holds, rate limits | Redis 7 (Lettuce, Lua scripts) |
| Durable data | PostgreSQL 17, Flyway, Spring Data JDBC + `JdbcClient` (**no JPA**) |
| Messaging | Redpanda (Kafka API) via Spring for Apache Kafka |
| Resilience | Resilience4j |
| Rate limiting | Bucket4j with Redis-backed buckets |
| Live updates | Server-Sent Events |
| UI | Thymeleaf + HTMX (+ SSE extension), one small chart library |
| Observability | Micrometer, OpenTelemetry, Prometheus, Tempo, Grafana |
| Tests | JUnit 6, AssertJ, Testcontainers, ArchUnit, Awaitility, k6 |
| Delivery | Docker (multi-arch, arm64 required), GitHub Actions, GHCR, Helm, k3s, Terraform (OCI) |

Versions of libraries come from the Spring Boot and Spring Cloud BOMs in the parent POM. Do not hardcode a version that a BOM already manages. Versions not managed by a BOM live in the parent POM `<properties>` and nowhere else.

**Library APIs change between versions.** Before using an API from Spring Boot 4.x, Spring Cloud Gateway MVC, Bucket4j, Resilience4j or Testcontainers, check the current documentation for the managed version instead of relying on memory. If unsure, say so and ask.

---

## 3. Repository layout

```
flash-sale-engine/
├── pom.xml                      # parent: BOMs, plugin management, module list
├── mvnw, .mvn/                  # Maven Wrapper
├── CLAUDE.md                    # this file
├── README.md                    # pitch, demo link, video, results, run locally
├── platform/                    # shared libraries, no business logic
│   ├── web/                     # problem details, request id filter, MDC, error codes base
│   ├── security/                # HMAC token and cookie signer/verifier
│   ├── events/                  # event envelope, event records, JSON Schemas (the contracts)
│   ├── outbox/                  # outbox writer, relay, inbox helper
│   └── test-support/            # Testcontainers @ServiceConnection configs, test utilities
├── services/
│   ├── gateway/                 # Spring Cloud Gateway MVC, buyer cookie, Bucket4j
│   ├── waiting-room/            # queue, positions, admission loop, SSE
│   ├── inventory/               # stock gate (Lua), holds, sweeper
│   ├── orders/                  # checkout, Postgres backstop, outbox, saga reactions
│   ├── payment/                 # PSP calls with Resilience4j, outbox
│   ├── fake-psp/                # slow and failing payment provider
│   ├── sale-control/            # sale lifecycle, demo runs, dashboard SSE, reconciler, web UI, naive sandbox
│   └── load-simulator/          # simulated buyers
├── deploy/
│   ├── docker-compose.yml       # local Redis, Postgres, Redpanda (+ observability from Phase 4)
│   ├── postgres/init/           # schemas and per-service users
│   ├── helm/flash-sale/         # umbrella chart (Phase 5)
│   ├── terraform/oci/           # Oracle Cloud VM + network (Phase 5)
│   ├── grafana/                 # provisioned dashboards
│   └── secrets/                 # SOPS-encrypted values only, never plain text
├── load-tests/k6/               # spike.js, queue-burst.js, soak.js, unprotected.js
├── scripts/                     # dev-up.sh, dev-down.sh, chaos scripts
├── docs/
│   ├── design.md                # the system design (source of truth)
│   ├── adr/                     # NNNN-title.md decision records
│   ├── runbooks/                # deploy, restore, rotate secrets
│   └── results/                 # k6 summaries, Grafana screenshots, chaos results
└── .github/workflows/           # ci.yml, images.yml, deploy.yml, nightly.yml, uptime.yml
```

### 3.1 Inside a service

Hexagonal-lite, package by layer inside the service root `io.github.akbyk.flashsale.<service>` (service name without dashes, e.g. `waitingroom`, `salecontrol`, `loadsimulator`):

```
io.github.akbyk.flashsale.inventory
├── InventoryApplication.java
├── api/                 # @RestController, request/response DTOs (records), exception handlers
│   └── dto/
├── application/         # use cases (@Service), orchestration, transactions, ports (interfaces)
├── domain/              # pure Java: entities, value objects, state machines, domain errors. NO Spring imports.
├── infrastructure/
│   ├── redis/           # Lua script executors, Redis adapters
│   ├── persistence/     # JdbcClient / Spring Data JDBC repositories, row mappers
│   ├── messaging/       # Kafka listeners and publishers
│   └── http/            # RestClient adapters to other services
└── config/              # @Configuration, @ConfigurationProperties records
```

Lua scripts: `src/main/resources/lua/<name>.lua`. Flyway migrations: `src/main/resources/db/migration/V<n>__<description>.sql`.

ArchUnit enforces: `domain` depends on nothing Spring or infrastructure; `api` goes through `application`; only `infrastructure.redis` touches Redis; only `infrastructure.persistence` touches SQL; no service uses another service's classes; only `salecontrol.naive` touches the `sandbox` schema (from P3-6). The rules are in `platform/test-support`, and every service runs them through `ServiceArchitectureTest`.

---

## 4. Commands

Prerequisites: JDK 25 and Docker running. Nothing else needs installing.

```bash
# Full build: compile, unit + Lua + integration + concurrency tests, ArchUnit, Spotless check
./mvnw -B verify

# Fast feedback on one service (and the modules it depends on)
./mvnw -pl services/inventory -am verify

# Run a single test class or method: -Dit.test for *IT classes, -Dtest for *Test classes
./mvnw -pl services/inventory -am verify -Dit.test=ReserveScriptIT -Dfailsafe.failIfNoSpecifiedTests=false
./mvnw -pl services/inventory -am verify -Dit.test='ReserveScriptIT#twoHundredBuyersGetExactlyTenUnits' -Dfailsafe.failIfNoSpecifiedTests=false

# Format code (run before every commit)
./mvnw spotless:apply

# Local infrastructure (Redis, Postgres, Redpanda)
./scripts/dev-up.sh            # docker compose -f deploy/docker-compose.yml up -d
./scripts/dev-down.sh          # stop and remove volumes

# Run one service against local infrastructure
# (spring-boot:run does not work here: alone it cannot find the platform modules, with -am it also tries to run the parent)
./mvnw -pl services/inventory -am package -DskipTests
java -jar services/inventory/target/inventory-0.1.0-SNAPSHOT.jar --spring.profiles.active=local

# Load test (from outside the server, never on the VM itself)
k6 run load-tests/k6/spike.js -e BASE_URL=http://localhost:8080

# Helm and Terraform checks (Phase 5)
helm lint deploy/helm/flash-sale
terraform -chdir=deploy/terraform/oci fmt -check && terraform -chdir=deploy/terraform/oci validate
```

Unit tests are `*Test.java` (Surefire); tests that start containers or Spring contexts are `*IT.java` (Failsafe). Both run in `verify`.

Default local ports: gateway 8080, waiting-room 8081, inventory 8082, orders 8083, payment 8084, fake-psp 8085, sale-control 8086, load-simulator 8087, Redis 6379, Postgres 5432, Redpanda 19092 (Kafka API), Grafana 3000.

---

## 5. Coding conventions

### 5.1 General

- Java 25 features are welcome when they make code clearer: records, sealed interfaces for results and errors, pattern matching for `switch`, text blocks for SQL. Do not use preview features.
- **Constructor injection only.** No `@Autowired` on fields. Single-constructor classes need no annotation.
- **Immutability by default.** Records for DTOs, events, config and value objects. No setters on domain objects; state changes go through methods that check the transition.
- **No `null` in public APIs.** Return `Optional` for "maybe not found"; use sealed result types for outcomes with several branches (e.g. `ReservationResult` = `Held | AllUnitsHeld | SoldOut | AlreadyReserved | NotAdmitted`).
- **Time:** inject `java.time.Clock`; never call `Instant.now()` or `System.currentTimeMillis()` directly in business code. Store and transmit UTC.
- **Ids:** UUIDv7 generated in Java via one `IdGenerator` in `platform/web`.
- **Money:** `long` minor units + currency code. Never `double` or `float`.
- Keep methods short and names honest. Prefer a clear 15-line method over a clever 5-line one.

### 5.2 DTOs versus domain versus rows

- `api/dto`: request and response records, validated with Bean Validation (`@NotNull`, `@Positive`, …). They never leave the `api` package.
- `domain`: the model the business rules run on. Never annotated for JSON or SQL.
- `infrastructure/persistence`: row records or Spring Data JDBC aggregates that map tables.
- Map by hand with small static methods (`ReservationResponse.from(Hold hold)`). No MapStruct unless a mapping becomes genuinely repetitive (ask first).
- Event payloads are records in `platform/events`; services do not define their own copies.

### 5.3 REST

- Public paths under `/api/v1`, internal under `/internal/v1`, admin under `/admin/v1`. Plural nouns, kebab-case, ids in the path.
- Write endpoints accept `Idempotency-Key` and behave idempotently.
- Status codes and error codes follow `docs/design.md` §6.9. Errors are RFC 9457 Problem Details via the shared handler in `platform/web`, always with `code` and `traceId`.
- Never return entities or rows directly from a controller.

### 5.4 Error handling

- Expected business outcomes (sold out, hold expired) are **results**, not exceptions, inside `domain` and `application`; the controller maps them to HTTP.
- Unexpected failures throw; the shared handler maps them to `500` with a generic message and logs the stack trace once.
- Never swallow an exception. Never `catch (Exception e)` without rethrowing or turning it into a defined result.
- **Fail closed on stock:** if Redis or a dependency cannot confirm a hold, the answer is "not sold" (`503 STOCK_UNAVAILABLE`), never "sold".

### 5.5 Logging

- SLF4J with parameterised messages (`log.info("Hold {} released", id)`), no string concatenation.
- Structured JSON logs in non-local profiles (Spring Boot structured logging). MDC carries `traceId`, `spanId`, `saleId`, `buyerId`.
- Levels: `ERROR` = needs a human; `WARN` = degraded but handled; `INFO` = lifecycle and business milestones (sale started, sold out); `DEBUG` = details. No `INFO` log per request on hot paths (use metrics).
- **Never log** tokens, cookies, secrets, passwords, full request bodies or idempotency key values.

### 5.6 Configuration

- Every setting goes through a `@ConfigurationProperties` record with `@Validated` and defaults. No scattered `@Value`.
- Profiles: `local` (docker compose), `test` (Testcontainers), `k8s` (cluster). No environment-specific values in code.
- Secrets only from environment variables or mounted Kubernetes Secrets. Local dev uses obviously fake values.

### 5.7 Naming

| Thing | Convention | Example |
|---|---|---|
| Maven module | kebab-case | `waiting-room` |
| Package | lowercase, no dashes | `io.github.akbyk.flashsale.waitingroom` |
| Use case class | verb + noun + `Service` or `UseCase` | `ReserveUnitService` |
| Port | noun + role | `StockGate`, `OrderRepository` |
| Adapter | technology + port | `RedisStockGate`, `JdbcOrderRepository` |
| Event | past tense fact | `OrderPlaced`, `PaymentFailed` |
| Topic | `<domain>.events.v<n>` | `orders.events.v1` |
| Redis key | `fs:<owner>:{saleId}:<thing>` | `fs:inv:{saleId}:stock` |
| Metric | `flashsale_<noun>_<unit or total>` | `flashsale_reservations_total` |
| Error code | UPPER_SNAKE | `HOLD_EXPIRED` |
| Migration | `V<n>__<snake_description>.sql` | `V1__create_orders.sql` |

### 5.8 Data ownership (hard rule)

A service reads and writes **only its own** Postgres schema and Redis keys (`docs/design.md` §8). To get another service's data, call its API or consume its events. Never share tables, never read another service's keys, never import another service's classes.

### 5.9 Concurrency rules

- Virtual threads are on everywhere. Put a semaphore bulkhead in front of every pooled resource (database, PSP, other services) sized just above the pool, and fail fast with `503` + `Retry-After` when full.
- No mutable state in singletons. No JVM locks in request paths. Leader election only through the Redis lease pattern in `docs/design.md` §6.2, or, for the outbox relay, a PostgreSQL advisory lock (ADR-014).
- Any check-then-act on shared state must be **one atomic step**: a Lua script, a conditional `UPDATE … WHERE`, or a unique constraint. Never read, decide in Java, then write.
- Every state transition is a conditional update on the expected current state.

---

## 6. Testing rules

- **Every feature ships with tests in the same PR.** No "tests in a follow-up".
- **Real infrastructure in integration tests.** Use Testcontainers (Redis, PostgreSQL, Redpanda) through `platform/test-support` with `@ServiceConnection`. Do not mock Redis, SQL or Kafka in integration tests. No H2, no embedded Redis.
- **Every Lua script** has a test per branch, calling the script directly against a Redis container.
- **Anything touching stock, holds, capacity or orders** needs a **concurrency test**: many virtual threads released together by a `CountDownLatch`, asserting the invariants from `docs/design.md` §3.3 (exact counts, `oversold = 0`, conservation of stock). The seven tests in §14.2 must exist and stay green.
- **Every event consumer** has a duplicate-delivery test (same event twice → same final state).
- **Every new event or field** updates its JSON Schema in `platform/events` and the contract test.
- Use AssertJ. Use Awaitility for async assertions, never `Thread.sleep` in tests.
- Inject a controllable `Clock` to test expiry; do not wait for real time to pass.
- Unit tests must not need Docker. Integration tests are named `*IT`.
- Tests clean up their own keys and rows; they must pass in any order and in parallel.
- Mocks (Mockito) only for collaborators at the edge of a unit test, never for the thing under test.
- A bug fix starts with a failing test that reproduces it.

Coverage is reported by JaCoCo. There is no hard gate, but `domain` and `application` packages are expected to be well covered; a PR that lowers coverage there must explain why.

---

## 7. Git workflow

- `main` is always green and deployable. Direct pushes to `main` are not allowed.
- **One feature per branch, one branch per PR.** Branch names: `feat/p1-3-reservation-api`, `fix/sweeper-double-release`, `docs/adr-006-redpanda`, `chore/bump-testcontainers`. Include the roadmap id when there is one.
- **Small diffs.** Aim for under ~400 changed lines excluding generated files. If a PR grows past that, split it.
- **Conventional Commits:** `feat(inventory): add reserve.lua with idempotency`, `fix(orders): release capacity on cancelled order`, `test(inventory): race for last units`, `docs(adr): record choice of SSE`, `chore(build): add spotless`, `refactor`, `perf`, `ci`, `build`. Imperative mood, under 72 characters in the subject. Body explains *why* when not obvious.
- Squash merge PRs; the squash message follows Conventional Commits.
- PR description: **Before** paragraph, **After** paragraph, a one-line "How", the roadmap id, how it was tested, and a checklist from §9 below.
- Never commit secrets, `.env` files, Terraform state, IDE folders or build output.

---

## 8. How Claude works in this repo

1. **Read before writing.** At the start of a task, read this file, the relevant sections of `docs/design.md`, the relevant ADRs and the existing code in the area.
2. **Plan mode for anything non-trivial.** For any change touching more than one class, any stock/order/saga logic, any schema, any new endpoint or event: propose a plan first (files, approach, tests, risks) and wait for agreement before writing code.
3. **Follow the roadmap in order.** Work on the next PR in the current phase (§1 above and `docs/design.md` §17). Do not start later-phase work (e.g. Kubernetes before Phase 2 is green) unless Alaz asks.
4. **Never weaken the oversell guarantees.** Do not remove, bypass, relax or make optional: the Lua atomicity, the `sale_capacity` conditional update, the `committed_within_stock` check constraint, the partial unique index on active orders, idempotency keys, inbox deduplication, admission token verification, or the conditional state transitions. Do not add a flag that turns them off. If a task seems to need this, stop and explain why instead. The only place allowed to be unsafe is `salecontrol.naive` with the `sandbox` schema (ADR-011).
5. **Ask before adding a dependency.** Name the library, its purpose, its licence and why existing dependencies cannot do it. Prefer what the Spring BOMs already manage.
6. **Explain non-obvious code.** Alaz must be able to defend every line in an interview. For Lua scripts, concurrency code, SQL with locking, Resilience4j configuration and saga steps: add a short comment explaining *why*, and in the PR description or chat, explain how it works and what would break without it. When asked "walk me through this", explain in plain words without assuming the code is visible.
7. **Keep docs true.** If a change alters a decision, an API, an event, a key, a table, a flow or a number in `docs/design.md`, update the doc in the same PR. If it changes a recorded decision, add a new ADR that supersedes the old one (never silently edit an accepted ADR's decision).
8. **Small, verifiable steps.** Make the smallest change that works, run `./mvnw -pl <module> -am verify`, then continue. Run the full `./mvnw -B verify` before declaring a PR ready.
9. **Do not guess APIs.** If unsure how a library works in the managed version, check its docs or ask. Say when something is an assumption.
10. **Do not touch what is not in scope.** No drive-by refactors, renames or formatting changes outside the files the task needs (Spotless on touched files is fine).
11. **Report honestly.** If tests fail, show the failure. If something was skipped or is a stub, say so in the PR description. Never mark a test `@Disabled` or loosen an assertion to get green; fix the cause or ask.
12. **Security hygiene.** No secrets in code, logs, tests or commits. No `permitAll` on admin or internal routes.
13. **Resource awareness.** Everything must fit the 2 OCPU / 12 GB budget in `docs/design.md` §15.2. Flag any change that adds a process, raises memory limits or adds a heavy dependency.

---

## 9. Definition of done for a PR

A PR is ready to merge when **all** of these are true:

- [ ] It implements one roadmap item (or one clearly scoped fix) and nothing else.
- [ ] `./mvnw -B verify` passes locally and in CI.
- [ ] New behaviour has tests at the right level (§6): unit, Lua, integration with Testcontainers, and concurrency tests where stock, holds, capacity or orders are involved.
- [ ] Invariants I1–I5 (`docs/design.md` §3.3) are untouched or better protected; no guarantee listed in rule 4 of §8 above was weakened.
- [ ] Errors use Problem Details with a defined `code`; no stack traces leak to clients.
- [ ] New metrics, logs and trace spans exist for new behaviour where `docs/design.md` §13 expects them.
- [ ] Config is in `@ConfigurationProperties` with sensible defaults; no secrets committed.
- [ ] `docs/design.md`, ADRs, README and this file are updated if anything they describe changed.
- [ ] Code is formatted (`./mvnw spotless:apply`) and ArchUnit rules pass.
- [ ] The PR description has Before/After/How, the roadmap id and how it was tested.
- [ ] Alaz has read the diff and can explain it.

---

## 10. Quick reference: invariants

- **I1** Confirmed + pending orders ≤ total stock, per sale.
- **I2** At most one active hold and one active order per buyer per sale.
- **I3** Redis stock + active holds + committed = total + drift, where drift is normally 0 and the Postgres backstop makes it harmless.
- **I4** Every event changes state at most once.
- **I5** Every hold ends committed or released.

If a change could break one of these, write the test that would catch it first.
