# Flash Sale Engine: System Design

| | |
|---|---|
| **Author** | Alaz (Ayşe Akbıyık) |
| **Status** | Draft v1, ready to build Phase 0 |
| **Last updated** | 2026-12-22 |
| **Stack** | Java 25 (LTS), Spring Boot 4.2, Spring Cloud 2026.0, Redis, PostgreSQL, Redpanda, k3s on Oracle Cloud Always Free |
| **Companion files** | `CLAUDE.md` (how to work in this repo), `docs/adr/` (decision records) |

> **One-line summary.** A flash sale engine that lets thousands of buyers fight over a few hundred items at the same second, sells every item exactly once, never oversells, and lets anyone watch it happen live from a browser.

---

## Contents

1. [Problem statement](#1-problem-statement)
2. [Goals and non-goals](#2-goals-and-non-goals)
3. [Requirements](#3-requirements)
4. [Glossary](#4-glossary)
5. [Architecture overview](#5-architecture-overview)
6. [Services](#6-services)
7. [Core flows](#7-core-flows)
8. [Data model](#8-data-model)
9. [Consistency and concurrency: why oversell is impossible](#9-consistency-and-concurrency-why-oversell-is-impossible)
10. [Failure modes](#10-failure-modes)
11. [Rate limiting and bot protection](#11-rate-limiting-and-bot-protection)
12. [The demo experience](#12-the-demo-experience)
13. [Observability](#13-observability)
14. [Testing strategy](#14-testing-strategy)
15. [Deployment](#15-deployment)
16. [Security](#16-security)
17. [Roadmap](#17-roadmap)
18. [Architecture Decision Records](#18-architecture-decision-records)
19. [Open questions](#19-open-questions)
20. [Interview talking points](#20-interview-talking-points)

---

## 1. Problem statement

A flash sale puts a small, fixed stock on sale at a known moment ("500 limited sneakers at 12:00:00"). Demand arrives as a spike: thousands of people press **Buy** within the same second, many of them refreshing, retrying or running bots. A naive shop built as "read stock, check it is above zero, write stock minus one" breaks in three ways under that load:

1. **Overselling.** Two requests read `stock = 1` at the same moment, both pass the check, and both sell. The shop now owes an item it does not have.
2. **Collapse.** Every request hits the database at once. Connection pools fill, latency climbs, timeouts trigger retries, and retries make the spike worse.
3. **Unfairness.** Whoever has the fastest script wins. Real people see errors and give up.

This project builds the opposite: a small set of Spring Boot services that absorb the spike with a **virtual waiting room**, gate stock with **atomic operations in Redis**, back that gate with **constraints in PostgreSQL**, and finish orders asynchronously with **events, a transactional outbox and a saga** that compensates when payment fails.

It is a portfolio project. Every part exists to be *demonstrated* and *explained*: a visitor can start a sale, join the crowd, watch a live dashboard, and flip a switch that turns the protections off to watch the naive version oversell.

---

## 2. Goals and non-goals

### 2.1 Goals

| # | Goal | How we know it is met |
|---|---|---|
| G1 | **Never oversell** while protections are on. | `oversold = 0` on every protected run, checked by an independent reconciler, by concurrency tests in CI and by k6 runs. |
| G2 | **Survive the spike** on one free server. | k6 spike test of 3,000 buyers in 30 s passes the latency and error targets in §3.2 on the Oracle Always Free VM. |
| G3 | **Be fair.** First come, first served through a queue, one item per buyer. | Queue order is preserved; zero buyers hold more than one item per sale. |
| G4 | **Recover from failures** without breaking G1. | Payment failures, hold expiry, Redis or Redpanda restarts and duplicate events all keep the invariants (§9, §10). |
| G5 | **Be demoable by anyone in under two minutes.** | One public URL, one button, live numbers, a "break it" toggle, automatic reset. |
| G6 | **Show enterprise practice**, not only code. | Design doc, ADRs, CI, tests with real infrastructure, observability, infrastructure as code. |
| G7 | **Cost nothing to run.** | Everything fits Oracle Cloud Always Free (§15.2). |

### 2.2 Non-goals

- **Real payments, real user accounts, real shipping.** Payment is a fake provider that fails on purpose. Buyers are anonymous.
- **High availability.** One VM, one node. We design so the move to several nodes is clear (§15.8), but we do not run it.
- **Multi-region, multi-tenant, multi-currency.** One region, one shop, one currency (TRY).
- **Carts with many products.** A sale offers one product; a buyer reserves one unit.
- **A polished storefront.** The UI is simple (HTML + HTMX). The backend is the product.
- **Autoscaling.** Resources are fixed on the free VM. We cap the demo load instead (§12.5).

---

## 3. Requirements

### 3.1 Functional requirements

| ID | Requirement |
|---|---|
| F1 | An operator (or a demo visitor) can **create and start a sale** with a product, a stock count, a per-buyer limit (default 1) and a duration. |
| F2 | A buyer can **join the waiting room** of a live sale and see their **position** and an **estimated wait**, updated live. |
| F3 | The system **admits** buyers from the front of the queue at a controlled rate and gives each one a short-lived **admission token** that is good for one hold. |
| F4 | An admitted buyer can **reserve** one unit. The reservation is a **hold** that expires after a fixed time (default 60 s) if not checked out. |
| F5 | A buyer with a hold can **check out**, which creates an **order** in `PENDING_PAYMENT`. |
| F6 | The order is **paid** asynchronously through a fake payment provider. Success confirms the order; failure cancels it and **returns the unit to stock**. |
| F7 | Expired holds **return their unit to stock** automatically. |
| F8 | When no unit is free, admission **pauses** and waiting buyers are told that all units are held. A returned unit admits the next buyer. The sale is **sold out** only when every unit is committed to a confirmed order (ADR-015). |
| F9 | A **live dashboard** shows stock, queue length, admissions, reservations, orders per second, payment outcomes, latency and an **oversold** counter. |
| F10 | A **load simulator** can launch a configurable crowd of simulated buyers (capped) through the real public path. |
| F11 | A **protection toggle** runs the next sale through a deliberately naive path in a sandbox, so a visitor can watch it oversell. |
| F12 | A sale **resets automatically** after it ends, so the next visitor finds a fresh demo. |
| F13 | All write endpoints accept an **`Idempotency-Key`**; retries with the same key return the same result. |

### 3.2 Non-functional requirements

The numbers below are **targets for the Oracle Always Free deployment**. Phase 6 replaces them with measured k6 results; the README shows the measured numbers.

| ID | Quality | Target |
|---|---|---|
| N1 | **Correctness** | Oversold units = **0** on protected runs. Duplicate orders per buyer per sale = **0**. Lost confirmed orders = **0**. |
| N2 | **Queue join latency** | p99 < **100 ms** at **1,000 joins/s** burst. |
| N3 | **Reservation latency** | p99 < **150 ms** at **150 reservation attempts/s**, the rate at which the waiting room admits buyers. |
| N4 | **Checkout latency** | p99 < **250 ms** at **130 checkouts/s**, which is what 150 admissions/s produce at 85% checkout (order write only; payment is async). |
| N5 | **End-to-end order time** | 95% of paid orders reach `CONFIRMED` within **5 s** of checkout (fake payment latency included). |
| N6 | **Demo load** | A run of **3,000 simulated buyers** over **30 s** completes with error rate < **1%** (excluding expected `ALL_UNITS_HELD` and `SOLD_OUT` answers). |
| N7 | **Dashboard freshness** | Numbers on screen are less than **1 s** old. |
| N8 | **Recovery** | A crashed service pod is back within **60 s**; invariants N1 hold throughout. |
| N9 | **Resource budget** | Whole stack fits in **2 OCPUs and 12 GB RAM** with at least **3 GB** memory headroom (§15.2). |
| N10 | **Cost** | **0 TL / month**. |
| N11 | **Operability** | Every service exposes health, metrics and traces; every alert-worthy event has a metric. |
| N12 | **Maintainability** | `./mvnw verify` passes from a clean clone with only JDK 25 and Docker installed; CI runs on every pull request. |

### 3.3 Invariants

These are the rules the whole design protects. Tests assert them; the reconciler checks them in production; CLAUDE.md forbids weakening them.

- **I1 (no oversell):** for each sale, `confirmed orders + pending orders ≤ total stock`.
- **I2 (one per buyer):** for each sale, each buyer has at most one active hold and at most one non-cancelled order.
- **I3 (stock conservation in Redis):** `stock remaining + active holds + committed units = total stock + drift`, where `drift` is a measured counter that is normally 0 and that the Postgres backstop makes harmless (§9.5).
- **I4 (exactly-once effect):** every event changes state at most once, even if it is delivered twice.
- **I5 (no stuck units):** every hold ends as either committed or released; no unit stays held forever.

---

## 4. Glossary

| Term | Meaning |
|---|---|
| **Sale** | One product offered with a fixed stock between a start and an end time. Identified by `saleId` (UUIDv7). |
| **Buyer** | An anonymous visitor or a simulated buyer, identified by `buyerId` (UUIDv7 in a signed cookie, or generated by the simulator). |
| **Waiting room / queue** | The ordered line of buyers waiting to be allowed to reserve. |
| **Admission** | Letting a buyer out of the queue. They receive an **admission token**. |
| **Admission token** | A signed, short-lived (60 s) token, good for one hold, that says "this buyer may try to reserve in this sale". |
| **Hold / reservation** | One unit set aside for one buyer for a short time. States: `HELD`, `CHECKING_OUT`, `COMMITTED`, `RELEASED`. |
| **Checkout** | Turning a hold into an order. |
| **Order** | The durable record of a purchase. States: `PENDING_PAYMENT`, `CONFIRMED`, `CANCELLED`. |
| **All units held** | No unit is free right now, but some are only on hold or waiting for payment, so they may come back. |
| **Sold out** | Every unit is committed to a confirmed order. Final. |
| **Committed unit** | In Postgres (`sale_capacity.committed`): a unit that belongs to a pending or confirmed order. In Redis (`fs:inv:{saleId}:committed`): a unit whose order is confirmed. |
| **Backstop** | The Postgres constraints that refuse an order if it would oversell, even if Redis was wrong. |
| **Outbox** | A table where a service writes events in the same transaction as its state change, later published to Redpanda. |
| **Inbox** | A table of processed event ids, used to ignore duplicates. |
| **Saga** | A chain of local transactions linked by events, with compensating steps when one fails. |
| **Run** | One demo sale started from the dashboard, protected or unprotected. |
| **Sandbox sale** | An unprotected demo run that uses separate tables and keys and never touches the real path. |

---

## 5. Architecture overview

### 5.1 Context

```mermaid
flowchart LR
    visitor([Recruiter / visitor<br/>browser])
    sim([Load simulator<br/>3,000 fake buyers])
    subgraph fse[Flash Sale Engine on one Oracle Always Free VM]
        direction LR
        gw[API Gateway]
    end
    graf([Grafana<br/>read-only])
    visitor -->|HTTPS| gw
    sim -->|real public path| gw
    visitor -.->|optional| graf
```

### 5.2 Containers

```mermaid
flowchart TB
    subgraph edge[Edge]
        traefik[Traefik ingress<br/>TLS, k3s built-in]
        gw[gateway<br/>Spring Cloud Gateway MVC<br/>routing, Bucket4j rate limits,<br/>buyer cookie]
    end

    subgraph services[Spring Boot services, Java 25, virtual threads]
        wr[waiting-room<br/>queue, positions, admission,<br/>SSE to buyers]
        inv[inventory<br/>stock gate, holds,<br/>expiry sweeper]
        ord[orders<br/>checkout, Postgres backstop,<br/>outbox]
        pay[payment<br/>charges via fake PSP,<br/>Resilience4j, outbox]
        psp[fake-psp<br/>slow and failing on purpose]
        ctl[sale-control<br/>sale lifecycle, demo controls,<br/>dashboard SSE, web UI]
        simsvc[load-simulator<br/>simulated buyers]
    end

    subgraph data[Data and messaging]
        redis[(Redis<br/>queue, stock, holds,<br/>rate limit buckets)]
        pg[(PostgreSQL<br/>schemas: orders, payment,<br/>sale_control, sandbox)]
        rp[[Redpanda<br/>orders.events.v1<br/>payments.events.v1<br/>inventory.events.v1<br/>sales.events.v1]]
    end

    subgraph obs[Observability]
        otel[OTel Collector]
        prom[(Prometheus)]
        tempo[(Tempo)]
        grafana[Grafana]
    end

    traefik --> gw
    gw --> wr & inv & ord & ctl
    simsvc --> gw
    wr --> redis
    inv --> redis
    ord --> pg
    ord -->|sync: start checkout| inv
    ord -- outbox --> rp
    pay -- outbox --> rp
    pay --> pg
    pay --> psp
    rp --> pay & ord & inv & wr & ctl
    ctl --> pg
    ctl --> redis
    ctl -->|start run| simsvc
    ctl -- outbox --> rp
    services -. metrics, traces .-> otel
    otel --> prom & tempo
    prom & tempo --> grafana
```

### 5.3 Design principles

1. **Absorb, then admit.** The waiting room soaks up the spike cheaply in Redis. Only a controlled trickle of buyers reaches the expensive path.
2. **Fast gate, durable backstop.** Redis decides quickly who gets a unit. Postgres has the final word and can refuse an order Redis let through.
3. **Each service owns its data.** No service reads another service's tables or Redis keys. They talk through APIs and events.
4. **Synchronous where the buyer is waiting, asynchronous where they are not.** Join, reserve and checkout answer immediately. Payment and confirmation happen through events.
5. **Every message can arrive twice.** Consumers are idempotent. Events that must not be lost go through an outbox; inventory, which has no database, re-sends its current state instead (ADR-014).
6. **Fail closed on stock.** When in doubt (Redis down, timeout, unknown state), the answer is "not sold", never "sold".
7. **The demo is a feature.** Load caps, resets and the sandbox are designed and tested like any other feature.

### 5.4 Technology choices at a glance

| Concern | Choice | Why (full reasoning in §18) |
|---|---|---|
| Language and runtime | Java 25 LTS | Current LTS; virtual threads without pinning on `synchronized` (JEP 491). |
| Framework | Spring Boot 4.2, Spring MVC on virtual threads | Blocking code that reads simply, high concurrency without WebFlux complexity. |
| Gateway | Spring Cloud Gateway Server Web MVC (Spring Cloud 2026.0) | Same programming model as the services; Bucket4j rate limit filter built in. |
| Build | Maven multi-module with the Maven Wrapper | Common in enterprise teams; one `./mvnw verify` for everything. |
| Queue, stock, holds | Redis 7 with Lua scripts | Single-threaded atomic scripts make the stock check and decrement one step. |
| Durable data | PostgreSQL 17 | Constraints and conditional updates give the backstop; schema per service. |
| SQL access | Spring Data JDBC + `JdbcClient`, Flyway | Explicit SQL for the hot paths; no lazy loading surprises. |
| Messaging | Redpanda (Kafka API) | Kafka-compatible, single binary, far less memory than Kafka + KRaft. |
| Live updates | Server-Sent Events | One-way server push is all we need; works through any proxy; HTMX supports it. |
| Rate limiting | Bucket4j with Redis-backed buckets | Shared limits across gateway replicas. |
| Resilience | Resilience4j | Timeouts, retries, circuit breakers and bulkheads around the fake PSP and Redis. |
| Observability | Micrometer, OpenTelemetry, Prometheus, Tempo, Grafana | Industry standard; metrics also feed the dashboard. |
| Tests | JUnit 6, AssertJ, Testcontainers, ArchUnit, Awaitility, k6 | Real Redis, Postgres and Redpanda in tests; architecture rules enforced. |
| Delivery | Docker (multi-arch, arm64), GitHub Actions, GHCR, Helm, k3s, Terraform | Free, standard and fits one ARM VM. |

---

## 6. Services

Every service is a Spring Boot application in its own Maven module under `services/`. All public routes go through the gateway under `/api/v1`. Internal routes live under `/internal/v1` and are **not** routed by the gateway; inside k3s they are reachable only from the cluster (NetworkPolicy, §16).

Common to all services:

- `spring.threads.virtual.enabled=true`.
- Actuator: `/actuator/health/{liveness,readiness}`, `/actuator/prometheus`.
- Errors as RFC 9457 Problem Details with a stable `code` (§6.9).
- Structured JSON logs with `traceId`, `spanId`, `saleId`, `buyerId` in MDC.
- Configuration through `@ConfigurationProperties` records, validated at startup.

### 6.1 gateway

**Responsibility.** Single public entry point. Routes `/api/v1/**` to services, sets and verifies the buyer cookie, applies rate limits, adds a request id, strips internal headers from outside requests.

**Owns.** Rate limit buckets in Redis (`fs:gw:rl:*`). No database.

**Key behaviour.**

- **Buyer identity.** If a request has no valid `fs_buyer` cookie, the gateway creates a `buyerId` (UUIDv7), signs it with HMAC-SHA256 and sets it as an `HttpOnly; Secure; SameSite=Lax` cookie with the value `<buyerId>.<signature>`, where the signature is `base64url(hmac("buyer-cookie:" + buyerId))`. The cookie lives for 30 days, so a buyer who closes the browser keeps their place and their orders. It forwards the verified id downstream as `X-Buyer-Id`. The cookie itself is not forwarded. A page that sends two requests at the same moment before it has a cookie would get two buyers, so the page itself must come through the gateway and set the cookie first (P3-4).
- **Internal headers.** `X-Buyer-Id`, `X-Sim-*`, `X-Load-Test-Key`, `X-Forwarded-*` and `Forwarded` from outside are removed before a request is forwarded.
- **Request id.** Service and client get the same `X-Request-Id` (§6.9).
- **Time limits.** 2 s to connect (in a sudden crowd, a connection attempt can get lost, and Linux repeats it only after 1 s) and 10 s for an answer, which is longer than the services' own limits, so a buyer normally gets the service's more exact error. Live streams get 11 minutes, because the waiting room ends them after 10. The gateway never repeats a request: the first attempt may have worked, and only the client can repeat it safely, with the same `Idempotency-Key`.
- **Shutdown.** Normal requests may finish. Open streams are cut after 12 s, and browsers connect again by themselves.
- **Simulated buyers.** The load simulator sends `X-Sim-Buyer: <buyerId>` and `X-Sim-Key: <secret>`. Only requests from inside the cluster with the right key may use this; the gateway then forwards the simulated id as `X-Buyer-Id` and applies the simulator's own bucket (§11).
- **Load-test access.** k6 runs from one address, so the per-IP limit would block it. When `flashsale.gateway.load-test.enabled` is true (default **false**), a request with a valid `X-Load-Test-Key` uses a separate load-test bucket instead of the per-IP bucket. Nothing else changes: the buyer cookie, per-buyer limit, queue, token and stock checks all still apply. It is switched on by configuration for a test window and off again afterwards.
- **Routing table.** The paths are listed one by one with their method, and ids must look like UUIDs. A pattern such as `/queue/**` would also match `/queue/../../internal`, and the gateway would forward that unchanged. Everything else gets `404`, also a known path with another method.

| Method and path | Target |
|---|---|
| `POST /api/v1/sales/{saleId}/queue`; `GET`, `DELETE …/queue/me`; `GET …/queue/me/stream` | waiting-room |
| `POST /api/v1/sales/{saleId}/reservations`; `DELETE …/reservations/{reservationId}`; `GET …/stock` | inventory |
| `POST /api/v1/orders`; `GET /api/v1/orders/{orderId}` | orders |
| `/api/v1/demo/…` (from P1-10), the web pages (from P3-4) | sale-control |

### 6.2 waiting-room

**Responsibility.** Holds the queue for each live sale, tells buyers their position, admits buyers at a controlled rate and issues admission tokens.

**Owns.** Redis keys `fs:wr:{saleId}:*` and `fs:wr:sales` (§8.2). Lua scripts in `src/main/resources/lua/`.

**Public API.**

| Method and path | Purpose | Responses |
|---|---|---|
| `POST /api/v1/sales/{saleId}/queue` | Join the queue. Idempotent per buyer: joining twice keeps the place, and a buyer who can still use their admission gets it again. | `202` with the body of `GET …/queue/me` while waiting; `200` with the admission; `404 SALE_NOT_FOUND`; `409 SALE_NOT_LIVE`; `409 SOLD_OUT`; `503 QUEUE_UNAVAILABLE` |
| `GET /api/v1/sales/{saleId}/queue/me` | Poll own status. | `200 {status, allUnitsHeld?, position?, estimatedWaitSeconds?, pollAfterSeconds?, admissionToken?, admissionExpiresAt?}` with `status` in `WAITING`, `ADMITTED`, `ADMISSION_EXPIRED`, `SOLD_OUT`, `SALE_ENDED`, `NOT_IN_QUEUE`. `allUnitsHeld` and the numbers are only there while waiting, the token and its expiry only while admitted. |
| `GET /api/v1/sales/{saleId}/queue/me/stream` | SSE stream of own status, see "Live updates" below. | `200` with `text/event-stream`; `404 SALE_NOT_FOUND`; `503 QUEUE_UNAVAILABLE` |
| `DELETE /api/v1/sales/{saleId}/queue/me` | Leave the queue. A buyer who was already admitted gives up their turn. | `204` |

**Internal API.** `POST /internal/v1/sales/{saleId}/open` and `/close` (both can be repeated; a closed sale never opens again), and `DELETE /internal/v1/sales/{saleId}` to reset (Phase 1, called by sale-control; replaced by `sales.events.v1` in Phase 2). `GET /internal/v1/sales/{saleId}/readiness` (Phase 2, §7.8). `GET /internal/v1/sales/{saleId}/stats` for the dashboard.

**Admission loop.** Runs every 100 ms for every sale in `fs:wr:sales`, where opening puts it. Per sale, one replica at a time holds a lease (`lease.lua` on `fs:wr:{saleId}:leader`, 1 s, renewed each round). The lease only saves double work: `admit.lua` checks every limit itself, so two loops at once are still correct. Each round:

1. Reads the buyers with an unused admission and sends them to inventory (`POST /internal/v1/sales/{saleId}/stock-check`, §6.3). The answer has the free units and which of these buyers have a unit by now, both from the same moment. In Phase 2, `StockLevelChanged` can replace the first part.
2. Computes `places = ⌈remaining × admissionFactor⌉`, the number of buyers who may have an unused admission at the same time. `admissionFactor` (default 1.5) lets in a few more buyers than there are units, because some never reserve. Rounding up gives the last unit two buyers, so one silent buyer cannot block it for a minute.
3. Runs `admit.lua`, one atomic step. It removes buyers who have reserved and expired admissions from the unused ones. It then lets in `min(pace, places − unused)` buyers with `ZPOPMIN`, and writes an admission record for each, valid for 60 s.

**Pace.** The target is `R` buyers per second (config, default 150). Every millisecond earns `R` credits and one buyer costs 1,000, so the pace is exact even when rounds come late. At most two rounds' worth can be saved up, so a pause never ends in a rush.

**No answer from inventory** (timeout 200 ms): nobody is let in this round, and everyone keeps their place. There is no retry, because the next round comes 100 ms later anyway.

**Delivery.** The token is not stored. Each poll signs it again from the admission record, which always gives the same token. If the service crashes right after a round, the buyer still gets it.

When no unit is free, admission pauses and waiting buyers see `allUnitsHeld`. They keep their place and new buyers may still join. When a unit returns (payment failed, hold expired), it goes to an already admitted buyer who retries, or the loop admits the next in line. Only when `committed = total` does the loop stop for good: it sets the state to `SOLD_OUT` and takes the sale off its list (ADR-015).

| Script | What it does atomically |
|---|---|
| `join.lua` | Checks the sale, then returns a valid admission, the existing place, or a new place at the back. |
| `status.lua` | Reads everything `GET …/queue/me` needs. |
| `leave.lua` | Removes the place in line and the admission. The token cannot be recalled, but it is still good for only one hold. |
| `lease.lua` | Takes a free lease or renews the caller's own. |
| `admit.lua` | One round of the admission loop, see above. |

**Poll pace.** Clients that poll wait `pollAfterSeconds` before asking again, so the server controls the load. The first 50 in line get 1 s. Everyone else gets `queueLength / 150`, kept between 2 and 15 s. A full queue of 3,000 therefore polls about 250 times a second instead of about 2,000.

**Live updates.** `GET …/queue/me/stream` sends the current status at once and then every change. The data of each event is the same JSON as in `GET …/queue/me`.

| Event | Meaning | Ends the stream |
|---|---|---|
| `position` | The place in line or the estimated wait has changed. | |
| `all-held` | The line stands still because all units are held. | |
| `admitted` | The buyer's turn. Contains the token. | |
| `admission-expired` | The token was not used in time. Join again. | Yes |
| `sold-out`, `sale-ended` | The sale is over. | Yes |
| `not-in-queue` | The buyer never joined, or has left. | Yes |
| `heartbeat` | Sent after 15 s of silence. It keeps proxies from closing the connection and finds out when the buyer has gone. | |

Each stream is one virtual thread that runs `status.lua` once a second. The admission loop does not push to the streams, because it may run on another replica than the one the buyer is connected to. So an event arrives up to a second late. During a short Redis outage the streams stay open. Every stream ends after 10 minutes, and all of them end when the service stops. A browser connects again by itself when a stream ends, so the page must close its side after an event that ends the stream. It does not try again after an error response such as `503`, so then the page itself must open a new stream after a short wait.

**Admission token.** A compact HMAC-SHA256 token (not a full JWT library, to keep it small and explainable):

```
payload = base64url(saleId | buyerId | jti | expiresAtEpochSeconds)
token   = payload + "." + base64url(hmac("admission-token:" + payload))
```

The purpose in front of the payload is part of the signature, so a signed buyer cookie can never pass as a token, even if both keys were set to the same value by mistake. Keys have at least 32 bytes. Both formats are implemented in `platform/security`.

Inventory verifies the signature with the shared secret in Java, but does not reject an expired token there: a retry may arrive after the expiry and must still get its first answer. `reserve.lua` therefore looks for that answer first, then checks expiry and burns the `jti` (`fs:inv:{saleId}:jti:{jti}`, `EX 120`) in the same atomic step that creates the hold, so a token yields at most one hold. A token is not burned when no unit is free, so the buyer can try again while it is valid.

**Estimated wait.** `position / max(measuredRate, 1)` seconds. The measured rate is the average of the last five full seconds, never above `R`. It counts how many buyers could have been let in, so a short line does not look like a slow one. Until a full second has been measured, `R` is used. While all units are held there is no estimate, because nobody knows when one comes back.

### 6.3 inventory

**Responsibility.** The stock gate. Turns admission tokens into holds, extends holds at checkout, commits or releases them when orders confirm or cancel, and returns expired holds to stock.

**Owns.** Redis keys `fs:inv:{saleId}:*` (§8.2). Lua scripts in `src/main/resources/lua/`.

**Public API.**

| Method and path | Purpose | Responses |
|---|---|---|
| `POST /api/v1/sales/{saleId}/reservations` | Reserve one unit. Headers: `Admission-Token`, `Idempotency-Key` (1 to 64 letters, digits, `-` or `_`, because it becomes part of a Redis key), and `X-Buyer-Id` from the gateway, which must match the token. | `201 {reservationId, expiresAt}`; `403 NOT_ADMITTED`; `409 ALL_UNITS_HELD`; `409 SOLD_OUT`; `409 ALREADY_RESERVED` (returns the existing reservation id); `503 STOCK_UNAVAILABLE` |
| `DELETE /api/v1/sales/{saleId}/reservations/{reservationId}` | Give the hold back before the checkout. The buyer comes from `X-Buyer-Id`. Another buyer's reservation looks like an unknown one. | `204`, also when repeated; `404 RESERVATION_NOT_FOUND`; `409 CHECKOUT_STARTED` |
| `GET /api/v1/sales/{saleId}/stock` | All counters, read in one step by `stock.lua`. Not cached: it is one fast Redis call. | `200 {remaining, held, committed, total, soldOut}`; `404 SALE_NOT_FOUND` |

**Internal API.**

| Method and path | Purpose |
|---|---|
| `POST /internal/v1/sales/{saleId}/arm` | Load `total` stock into Redis before a sale starts. Body `{total}`. Answers `204`. Idempotent per sale: a repeat never refills the stock, and a different total gets `409 SALE_ALREADY_ARMED`. |
| `POST /internal/v1/sales/{saleId}/reservations/{reservationId}/checkout` | Called by orders, which passes the buyer in `X-Buyer-Id`. Moves the hold from `HELD` to `CHECKING_OUT` and extends its expiry to 5 min. Safe to repeat: the same buyer gets the same answer while the hold is `CHECKING_OUT`. Answers `200 {expiresAt}`. Fails with `409 HOLD_EXPIRED`, `403 HOLD_NOT_OWNED` or `404 RESERVATION_NOT_FOUND`. |
| `POST /internal/v1/sales/{saleId}/reservations/{reservationId}/commit` | Phase 1 only, called by orders. Runs `commit.lua`. Answers `204`, also when repeated, or `404 RESERVATION_NOT_FOUND`. Replaced by `OrderConfirmed` in Phase 2. |
| `DELETE /internal/v1/sales/{saleId}` | Phase 1 only, called by sale-control. Clears the sale's keys. Replaced by `SaleReset` in Phase 2. |
| `GET /internal/v1/sales/{saleId}/readiness` | Phase 2. Whether the sale is armed here (§7.8). |
| `POST /internal/v1/sales/{saleId}/stock-check` | Called by the admission loop. Body `{buyerIds}`. Answers `200 {remaining, soldOut, holders}`, where `holders` are those of the given buyers who have a held or sold unit, or `404 SALE_NOT_FOUND`. |
| `GET /internal/v1/sales/{saleId}/stats` | Counters for the dashboard. |

**Lua scripts.**

| Script | Keys | What it does atomically |
|---|---|---|
| `arm.lua` | stock, total | If the sale has no total yet, set stock and total together. Otherwise change nothing and report whether the total is the same. |
| `reserve.lua` | stock, buyer-hold index, hold hash, expiry zset, idem key, jti, committed, total | If the idempotency key exists, return its stored result (this comes first, so a retry works even though the token is already burned). If the buyer already holds a unit, return `ALREADY_RESERVED` (before the token check, so a buyer who lost the idempotency key in a page refresh still learns which unit is theirs). If the token is burned or expired, return `NOT_ADMITTED`. If `stock ≤ 0`, return `SOLD_OUT` when `committed ≥ total`, else `ALL_UNITS_HELD`. Otherwise burn the `jti`, `DECR stock`, write the hold hash (`state=HELD`, `buyerId`, `expiresAt`), index it by buyer, add it to the expiry zset, store the idempotency result. |
| `checkout.lua` | hold hash, expiry zset | If the hold is `HELD`, belongs to the buyer and has not expired: set `CHECKING_OUT`, set the new `expiresAt`, update the zset score. If it is already `CHECKING_OUT` for the same buyer and has not expired: return success with the existing `expiresAt`, without extending it, so a retry after a timeout works but cannot hold a unit forever. |
| `commit.lua` | hold hash, expiry zset, committed counter, stock, drift, buyer-hold index | If the hold is `HELD` or `CHECKING_OUT`: set `COMMITTED`, remove from zset, `INCR committed`. If it was already `RELEASED` (late confirmation): set `COMMITTED`, `INCR committed`, take the unit back with `DECR stock` if `stock > 0`, else `INCR drift`, and put the hold back into the buyer index unless the buyer has a newer hold. If it is already `COMMITTED`: do nothing. |
| `release.lua` | hold hash, expiry zset, stock, buyer-hold index, drift | If the hold is `HELD` or `CHECKING_OUT`: set `RELEASED`, remove from zset and buyer index, then `DECR drift` if `drift > 0` (this unit was already sold to a late confirmation), else `INCR stock`. Any other state: do nothing. When the buyer asks for it, only a `HELD` unit of their own is released: during a payment it could otherwise be sold to someone else. Returns what happened. |
| `stock.lua` | total, stock, committed, expiry zset, buyer-hold index of the buyers in question | Reads all counters and which of these buyers have a unit. |
| `lease.lua` | sweeper lease | Takes a free lease or renews the caller's own. |
| `sweep.lua` | expiry zset, stock, holds, drift, buyer-hold index | Takes up to 200 members with score ≤ now, runs the release logic on each, returns the released ids. |

**Expiry sweeper.** Runs every 500 ms for every sale in `fs:inv:sales`, where arming puts it. Per sale, one instance at a time holds a lease (`lease.lua`). The lease only saves double work: two sweepers at once are still correct, because each hold can be released only once. Calls `sweep.lua` until it returns fewer than 200 ids. Publishes `HoldExpired` for each released hold (Phase 2). We do **not** rely on Redis key TTLs or keyspace notifications for expiry, because notifications are fire-and-forget and can be missed (ADR-004).

**Events without an outbox (Phase 2, ADR-014).** Inventory has no Postgres, so it cannot write an outbox row together with a Redis change. Instead, the sweeper leader reads the current counters and publishes them as `StockLevelChanged`: on change (at most 10/s) and at least once a second while the sale is live. A lost message is corrected by the next one. Consumers ignore a message older than the last one they applied. `HoldExpired` only feeds the dashboard's event log and is best effort.

**Consumers.** `OrderConfirmed` → `commit.lua`. `OrderCancelled` → `release.lua`. There is no inbox table: the state checks inside the scripts make a duplicate or late event harmless.

### 6.4 orders

**Responsibility.** Turns a checked-out hold into a durable order, enforces the Postgres backstop, publishes order events through the outbox and reacts to payment results.

**Owns.** Postgres schema `orders` (§8.1).

**Public API.**

| Method and path | Purpose | Responses |
|---|---|---|
| `POST /api/v1/orders` | Check out. Header `Idempotency-Key`. Body `{saleId, reservationId}`. | `202 {orderId, status: PENDING_PAYMENT}`; `409 HOLD_EXPIRED`; `403 HOLD_NOT_OWNED`; `404 RESERVATION_NOT_FOUND`; `404 SALE_NOT_FOUND`; `409 SOLD_OUT` (backstop refused); `409 ALREADY_ORDERED`; `422` validation or `IDEMPOTENCY_KEY_REUSED`; `503 STOCK_UNAVAILABLE` or `ORDERS_UNAVAILABLE` |
| `GET /api/v1/orders/{orderId}` | Order status for the buyer who owns it. | `200 {orderId, status, failureReason?}`; `404 ORDER_NOT_FOUND`, also for another buyer's order |

**Internal API.**

| Method and path | Purpose |
|---|---|
| `PUT /internal/v1/sales/{saleId}/capacity` | Phase 1 only, called by sale-control. Creates the `sale_capacity` row from `{totalStock, priceMinor, currency}`. Answers `204`. Idempotent: a repeat changes nothing, and different terms get `409 SALE_ALREADY_ARMED`. Replaced by `SaleArmed` in Phase 2. |
| `DELETE /internal/v1/sales/{saleId}` | Phase 1 only, called by sale-control. Resets the sale. Replaced by `SaleReset` in Phase 2. |
| `GET /internal/v1/sales/{saleId}/stats` | Order counts by status, `committed`, `oversold` and `duplicateBuyers`, computed from rows. Used by the reconciler, the dashboard and the Redis stock rebuild. |
| `GET /internal/v1/sales/{saleId}/readiness` | Phase 2. Whether the capacity row exists (§7.8). |

**Checkout algorithm** (details in §7.4):

1. Look up the idempotency key for this buyer; if present, return the stored response. Then look for an order with this reservation; if its owner asks, return it. Inventory cannot do this: it answers `HOLD_EXPIRED` for a sold unit.
2. Call inventory `POST /internal/v1/sales/{saleId}/reservations/{id}/checkout` with the verified buyer id (timeout 300 ms, no automatic retry: the buyer can retry with the same key, and inventory gives the same answer). On `HOLD_EXPIRED`, repeat step 1, because an equal request may have bought the unit in the meantime.
3. In **one transaction**: insert the idempotency record. Insert the order (one active order per `(sale_id, buyer_id)`, unique on `reservation_id`), copying the price from `sale_capacity`; the client never sends a price. Insert an `OrderPlaced` outbox row (Phase 2). Last, run the capacity update `UPDATE sale_capacity SET committed = committed + 1 WHERE sale_id = ? AND committed < total_stock`; if zero rows changed, roll back everything and answer `SOLD_OUT`. Commit. The update comes last because all checkouts of a sale wait for this row, which stays locked until the commit.

**Consumers.** `PaymentSucceeded` → set `CONFIRMED`, outbox `OrderConfirmed`. `PaymentFailed` → set `CANCELLED`, `committed = committed − 1`, outbox `OrderCancelled`. Both in one transaction with the inbox insert.

**Phase 1 (before events).** There is no payment yet; checkout marks the order `CONFIRMED` directly and calls inventory commit synchronously. Phase 2 replaces this with the saga.

### 6.5 payment

**Responsibility.** Charges orders through the fake payment provider, handles its failures with Resilience4j, and reports the result.

**Owns.** Postgres schema `payment` (§8.1).

**Consumer.** `OrderPlaced` → in one transaction insert the inbox row and a `payments` row (`PENDING`, unique on `order_id`). Then call the PSP outside the transaction, with the payment id as the PSP idempotency key. Record the outcome and write `PaymentSucceeded` or `PaymentFailed` to the outbox in one transaction.

**Resilience4j around the PSP call.**

| Pattern | Setting | Reason |
|---|---|---|
| TimeLimiter | 2 s | The PSP sometimes hangs on purpose. |
| Retry | 3 attempts, exponential backoff 200 ms → 800 ms with jitter, only on timeout and 5xx | Transient errors. Safe because the PSP call is idempotent on the payment id. |
| CircuitBreaker | open at 50% failures over 20 calls, half-open after 10 s | Stop hammering a broken PSP. While open, payments wait in `PENDING` and are retried by a scheduler. |
| Bulkhead | 50 concurrent calls | Virtual threads make it easy to start thousands of calls; the bulkhead keeps the PSP (and our memory) safe. |

**Outcome rules.** A declined card (4xx `DECLINED`) is final → `PaymentFailed`. A timeout after all retries → the scheduler retries later, up to 3 rounds (about 2 min in total), then `PaymentFailed` with reason `PSP_UNAVAILABLE`. The order's hold is in `CHECKING_OUT` for 5 min, so the unit stays reserved while payment retries.

**Admin API.** `GET /internal/v1/payments/{orderId}`.

### 6.6 fake-psp

**Responsibility.** Pretends to be an external payment provider that is slow and unreliable on purpose. Tiny app (`-Xmx96m`).

**API.** `POST /psp/v1/charges` with `{idempotencyKey, amount, currency}` → `200 {chargeId, status: CAPTURED}` or `402 {status: DECLINED}` or `503` or a hang until the client times out. Same idempotency key → same answer.

**Behaviour (configurable at runtime by sale-control).** Latency: log-normal, median 150 ms. Decline rate: 8%. Error rate (503): 3%. Hang rate: 2%. A `chaos` profile raises these for the demo.

### 6.7 sale-control

**Responsibility.** The control plane and the face of the demo. Owns sale definitions and their lifecycle, runs demo controls, aggregates live stats for the dashboard, runs the reconciler, and serves the web UI.

**Owns.** Postgres schema `sale_control`; Postgres schema `sandbox` (unprotected runs only, §12.4); Redis keys `fs:ctl:*`.

**Sale lifecycle.**

```mermaid
stateDiagram-v2
    [*] --> SCHEDULED: create
    SCHEDULED --> ARMED: stock loaded in inventory,<br/>capacity row in orders
    ARMED --> LIVE: start time reached
    LIVE --> SOLD_OUT: every unit committed
    LIVE --> ENDED: end time reached
    SOLD_OUT --> ENDED: final report frozen
    ENDED --> RESET: reset delay passed
    RESET --> [*]: keys and rows cleared
```

**Public API.**

| Method and path | Purpose | Responses |
|---|---|---|
| `POST /api/v1/demo/runs` | Start a demo run. Body `{protected: bool, buyers?: int}`. | `202 {runId, saleId}`; `409 RUN_IN_PROGRESS`; `429 COOLDOWN` |
| `GET /api/v1/demo/runs/current` | Current run, its sale and mode. | `200`; `404` |
| `GET /api/v1/demo/stats/stream` | SSE dashboard feed, one `stats` event every 500 ms. | `text/event-stream` |
| `GET /api/v1/demo/runs/{runId}/report` | Final numbers of a finished run. | `200` |

**Admin API** (Spring Security, single admin user, §16): `PUT /admin/v1/demo/limits`, `POST /admin/v1/demo/runs/current/stop`, `PUT /admin/v1/psp/behaviour`.

**Reconciler.** Every 5 s during a run and once at the end, it computes **from Postgres rows, not from counters**: `oversold = max(0, count(orders where status in (PENDING_PAYMENT, CONFIRMED)) − total_stock)` and `duplicateBuyers = count of buyers with > 1 active order`. Orders computes both and returns them from its internal stats API (no direct table access). These two numbers are the big red counters on the dashboard and are exported as metrics.

### 6.8 load-simulator

**Responsibility.** Plays the crowd. Each simulated buyer is a virtual thread that behaves like a person, through the **real gateway path**.

**Internal API.** `POST /internal/v1/simulations` `{saleId, buyers, rampSeconds, checkoutProbability, abandonProbability}` → `202 {simulationId}`; `GET /internal/v1/simulations/{id}`; `DELETE /internal/v1/simulations/{id}`.

**Simulated buyer script.**

1. Wait a random time inside the ramp window (default 20 s, so arrivals spike rather than all at one millisecond).
2. `POST queue` → poll `GET queue/me` after the returned `pollAfterSeconds`, with jitter (simulated buyers do not open SSE streams, to save connections).
3. When admitted, `POST reservations`. On `ALL_UNITS_HELD`, try again every 5 s with jitter until the admission expires, then give up. On `SOLD_OUT`, stop.
4. With probability `checkoutProbability` (0.85), `POST orders`; otherwise abandon and let the hold expire (exercises the sweeper).
5. Poll the order every 3 s until it is final; record the outcome.

**Caps.** Max 3,000 buyers per simulation, max one simulation at a time, max 400 requests/s total from the simulator (a shared Bucket4j bucket in the simulator itself). At the cap a request waits for its turn and is not dropped, so a short peak shows up as delay, not as errors. All configurable, all enforced server-side.

### 6.9 Error model

All errors use `application/problem+json`:

```json
{
  "type": "https://flash-sale.example/problems/sold-out",
  "title": "Sold out",
  "status": 409,
  "code": "SOLD_OUT",
  "detail": "Sale 0193f3c2-... has no stock left.",
  "instance": "/api/v1/sales/0193f3c2-.../reservations",
  "traceId": "4bf92f3577b34da6a3ce929d0e0e4736"
}
```

`traceId` is the trace id once tracing exists (P4-2). Until then it is the request id without dashes, which has the same 32-character format. The request id travels in `X-Request-Id`; only UUIDs are accepted, anything else is replaced.

General errors come from `platform/web`. Business codes are defined by the service that owns them.

| Code | HTTP | Meaning |
|---|---|---|
| `MALFORMED_REQUEST` | 400 | The request cannot be read: broken JSON, missing header, wrong type. |
| `VALIDATION_FAILED` | 422 | The request was read, but a field has an invalid value. `errors` lists the fields. |
| `INTERNAL_ERROR` | 500 | Unexpected failure. The cause is only in the logs. |
| `NOT_FOUND`, `METHOD_NOT_ALLOWED`, `UNSUPPORTED_MEDIA_TYPE`, … | 4xx, 5xx | Any other HTTP error uses the name of its status. |
| `SALE_NOT_FOUND` | 404 | Unknown sale. |
| `SALE_NOT_LIVE` | 409 | Sale not started yet or already ended. |
| `ALL_UNITS_HELD` | 409 | No unit is free right now, but one may come back. `Retry-After` header set. |
| `SOLD_OUT` | 409 | Every unit is sold (from Redis), or the Postgres backstop refused the order. |
| `NOT_ADMITTED` | 403 | Missing, invalid, expired or already used admission token. |
| `ALREADY_RESERVED` | 409 | Buyer already holds a unit in this sale. |
| `SALE_ALREADY_ARMED` | 409 | Internal: the sale was already set up with a different stock or price. |
| `ALREADY_ORDERED` | 409 | Buyer already has an order in this sale. |
| `ORDER_NOT_FOUND` | 404 | The buyer has no such order. |
| `HOLD_EXPIRED` | 409 | The hold ran out before checkout. |
| `HOLD_NOT_OWNED` | 403 | The reservation belongs to another buyer. |
| `CHECKOUT_STARTED` | 409 | The unit is being paid for or sold, so the buyer cannot give it back. |
| `RESERVATION_NOT_FOUND` | 404 | No such reservation in this sale. |
| `IDEMPOTENCY_KEY_REUSED` | 422 | Same buyer and key sent with a different request body. |
| `RATE_LIMITED` | 429 | Too many requests; `Retry-After` header set. |
| `RUN_IN_PROGRESS` | 409 | A demo run is already going. |
| `COOLDOWN` | 429 | Demo resting between runs; `Retry-After` set. |
| `STOCK_UNAVAILABLE` | 503 | Redis or inventory unreachable, too slow or circuit open. Fail closed: the unit may have been reserved, but the buyer is not told so. Repeating the request with the same `Idempotency-Key` gives the real answer. `Retry-After` set. |
| `QUEUE_UNAVAILABLE` | 503 | Redis unreachable or too slow for the waiting room. Joining again is safe. `Retry-After` set. |
| `SERVICE_UNAVAILABLE` | 503 | Gateway: a service is not reachable or hung up. `Retry-After` set. |
| `GATEWAY_TIMEOUT` | 504 | Gateway: a service took too long. The request may still have worked, so repeat it with the same `Idempotency-Key`. `Retry-After` set. |
| `ORDERS_UNAVAILABLE` | 503 | Postgres unreachable, too slow or overloaded. The order may exist. Repeating the request with the same `Idempotency-Key` gives the real answer. `Retry-After` set. |

### 6.10 Events

Every event uses one JSON envelope, defined once in `platform/events`:

```json
{
  "eventId": "0193f3c4-7d1e-7a2b-9c3d-4e5f6a7b8c9d",
  "type": "OrderPlaced",
  "version": 1,
  "occurredAt": "2026-12-22T12:00:01.234Z",
  "producer": "orders",
  "saleId": "0193f3c2-...",
  "aggregateId": "0193f3c4-...",
  "traceparent": "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01",
  "payload": { }
}
```

| Topic (partitions, key) | Event | Payload | Producer → consumers |
|---|---|---|---|
| `sales.events.v1` (3, saleId) | `SaleArmed` | `saleId, productName, totalStock, priceMinor, currency, perBuyerLimit, startsAt, endsAt, protected` | sale-control → inventory, orders, waiting-room |
| | `SaleStarted`, `SaleEnded`, `SaleReset` | `saleId` | sale-control → all three |
| `inventory.events.v1` (6, saleId) | `HoldExpired` | `reservationId, buyerId` | inventory → (dashboard stats) |
| | `StockLevelChanged` | `remaining, held, committed, total` (at most 10/s, and at least 1/s while live). Sold out means `committed ≥ total`, so there is no separate event for it. | inventory → waiting-room, sale-control |
| `orders.events.v1` (6, orderId) | `OrderPlaced` | `orderId, buyerId, reservationId, amount, currency` | orders → payment |
| | `OrderConfirmed` | `orderId, reservationId` | orders → inventory |
| | `OrderCancelled` | `orderId, reservationId, reason` | orders → inventory |
| `payments.events.v1` (6, orderId) | `PaymentSucceeded` | `paymentId, orderId, chargeId` | payment → orders |
| | `PaymentFailed` | `paymentId, orderId, reason` | payment → orders |

Rules: events are **facts in the past tense**; adding an optional field keeps the version; removing or changing a field means a new `version` and both versions consumed for one release; consumers ignore unknown fields. Keying by `orderId` keeps all events of one order in order on one partition. Each topic has a dead-letter topic `<topic>.dlt` for messages that fail after 5 retries.

---

## 7. Core flows

### 7.1 Happy path, end to end

```mermaid
sequenceDiagram
    autonumber
    actor B as Buyer
    participant G as gateway
    participant W as waiting-room
    participant I as inventory
    participant O as orders
    participant K as Redpanda
    participant P as payment
    participant F as fake-psp

    B->>G: POST /sales/{id}/queue
    G->>W: forward + X-Buyer-Id
    W-->>B: 202 position 1,284
    Note over W: admission loop pops buyers<br/>at about 150/s
    W-->>B: SSE admitted + token
    B->>G: POST /sales/{id}/reservations (token, Idempotency-Key)
    G->>I: forward
    I->>I: reserve.lua (atomic)
    I-->>B: 201 reservationId, expiresAt +60s
    B->>G: POST /orders (reservationId, Idempotency-Key)
    G->>O: forward
    O->>I: checkout(reservationId)
    I->>I: checkout.lua: CHECKING_OUT, +5 min
    O->>O: TX: capacity +1, insert order, outbox OrderPlaced
    O-->>B: 202 PENDING_PAYMENT
    O--)K: relay publishes OrderPlaced
    K--)P: OrderPlaced
    P->>F: charge (idempotency = paymentId)
    F-->>P: CAPTURED
    P--)K: PaymentSucceeded (via outbox)
    K--)O: PaymentSucceeded
    O->>O: TX: CONFIRMED, outbox OrderConfirmed
    O--)K: OrderConfirmed
    K--)I: OrderConfirmed
    I->>I: commit.lua: COMMITTED
    B->>G: GET /orders/{id}
    G->>O: forward
    O-->>B: CONFIRMED
```

### 7.2 Join the queue and get admitted

1. The buyer calls `POST /api/v1/sales/{saleId}/queue`. The gateway checks the rate limit and attaches `X-Buyer-Id`.
2. `join.lua` checks that the sale is open (`fs:wr:{saleId}:state`) and not sold out. The check is in the script, so nobody can join after the sale has closed.
3. In the same step: if the buyer is already in line, return their place. If they have an admission that is still valid, return that. Otherwise `INCR fs:wr:{saleId}:seq` for a sequence number and `ZADD fs:wr:{saleId}:queue <seq> <buyerId>`. Return `ZRANK` as the position.
4. Response `202 {status, position, estimatedWaitSeconds, pollAfterSeconds}`. A real visitor opens the SSE stream; simulated buyers poll.
5. The admission loop (§6.2) pops buyers from the front. For each, `admit.lua` takes them out of the line and writes `fs:wr:{saleId}:admitted:{buyerId}` with `jti` and `expiresAt` (60 s from now).
6. The buyer gets the token by SSE or by the next poll, which signs it from that record. If they do not use it within 60 s, it expires and their status becomes `ADMISSION_EXPIRED`. Because they are no longer in line, joining again gives them a new place at the back of the line.

**Why a sorted set with a sequence number and not the clock?** Two joins in the same millisecond would tie on a timestamp. `INCR` gives a strict total order, and the sequence number never repeats inside a sale.

**Why `ZRANK` for position?** It is O(log N) and exact. With 3,000 buyers that is trivial; at a million it is still fast.

### 7.3 Reserve a unit (the stock gate)

```mermaid
sequenceDiagram
    autonumber
    participant B as Buyer
    participant I as inventory
    participant R as Redis

    B->>I: POST reservations (Admission-Token, Idempotency-Key)
    I->>I: verify HMAC, saleId and buyerId match
    I->>R: EVALSHA reserve.lua
    alt idempotency key seen before
        R-->>I: stored reservationId, expiresAt
        I-->>B: same 201 as before
    else buyer already holds
        R-->>I: ALREADY_RESERVED, existing id
        I-->>B: 409 ALREADY_RESERVED
    else token burned or expired
        R-->>I: NOT_ADMITTED
        I-->>B: 403 NOT_ADMITTED
    else no unit free
        R-->>I: ALL_UNITS_HELD or SOLD_OUT
        I-->>B: 409, token not burned
    else unit free
        R-->>I: HELD, reservationId, expiresAt
        I-->>B: 201 Created
    end
```

`reserve.lua`, in plain words (the real script lives in `services/inventory/src/main/resources/lua/reserve.lua` and has a test per branch):

```lua
-- KEYS[1] stock            fs:inv:{saleId}:stock
-- KEYS[2] buyer index      fs:inv:{saleId}:buyer:{buyerId}
-- KEYS[3] hold hash        fs:inv:{saleId}:hold:{reservationId}
-- KEYS[4] expiry zset      fs:inv:{saleId}:expiry
-- KEYS[5] idempotency      fs:inv:{saleId}:idem:{buyerId}:{idempotencyKey}
-- KEYS[6] burned token     fs:inv:{saleId}:jti:{jti}
-- KEYS[7] committed        fs:inv:{saleId}:committed
-- KEYS[8] total            fs:inv:{saleId}:total
-- ARGV: reservationId, buyerId, nowMs, expiresAtMs, tokenAcceptedUntilMs

-- First: a retry must get its old answer, even though its token is burned by now.
local prior = redis.call('GET', KEYS[5])
if prior then return {'IDEMPOTENT', prior} end

-- Before the token check: after a page refresh, a buyer may have lost the key and burned the token.
local existing = redis.call('GET', KEYS[2])
if existing then return {'ALREADY_RESERVED', existing} end

if redis.call('EXISTS', KEYS[6]) == 1 or tonumber(ARGV[5]) <= tonumber(ARGV[3]) then
  return {'NOT_ADMITTED'}
end

local stock = tonumber(redis.call('GET', KEYS[1]) or '-1')
if stock <= 0 then
  local committed = tonumber(redis.call('GET', KEYS[7]) or '0')
  local total = tonumber(redis.call('GET', KEYS[8]) or '0')
  if committed >= total then return {'SOLD_OUT'} end
  return {'ALL_UNITS_HELD'}
end

-- Burned only together with a hold, so a crash or an empty shelf never costs the buyer their turn.
redis.call('SET', KEYS[6], '1', 'EX', 120)
redis.call('DECR', KEYS[1])
redis.call('HSET', KEYS[3], 'state', 'HELD', 'buyerId', ARGV[2],
           'createdAt', ARGV[3], 'expiresAt', ARGV[4])
redis.call('SET', KEYS[2], ARGV[1])
redis.call('ZADD', KEYS[4], ARGV[4], ARGV[1])
redis.call('SET', KEYS[5], ARGV[1] .. '|' .. ARGV[4], 'EX', 3600)
return {'HELD', ARGV[1], ARGV[4]}
```

Notes: stock that was never armed reads as `-1` with a total of 0 and answers `SOLD_OUT` (fail closed); `tokenAcceptedUntilMs` already includes the 2 s clock skew allowance; the idempotency value stores `expiresAt`, so a replay can return the full original answer. It needs no request hash, because the request has no body and the key already contains sale and buyer; `HSET` with several fields needs Redis 4+; every key contains the `{saleId}` hash tag, so all keys of one sale land on the same slot if we ever move to Redis Cluster.

### 7.4 Checkout and order creation (transactional outbox)

```mermaid
sequenceDiagram
    autonumber
    participant B as Buyer
    participant O as orders
    participant I as inventory
    participant DB as Postgres (orders)
    participant RL as Outbox relay
    participant K as Redpanda

    B->>O: POST /orders {saleId, reservationId} Idempotency-Key
    O->>DB: find idempotency key
    alt seen before
        DB-->>O: stored response
        O-->>B: same 202 as before
    else new
        O->>I: POST /internal/v1/sales/{saleId}/reservations/{id}/checkout
        alt hold expired or not owned
            I-->>O: 409 or 403
            O-->>B: 409 HOLD_EXPIRED or 403 HOLD_NOT_OWNED
        else ok
            I-->>O: 200 CHECKING_OUT, expiresAt +5 min
            O->>DB: BEGIN
            O->>DB: INSERT idempotency_keys
            O->>DB: INSERT orders (PENDING_PAYMENT)
            O->>DB: INSERT outbox (OrderPlaced)
            O->>DB: UPDATE sale_capacity SET committed = committed + 1<br/>WHERE sale_id = ? AND committed < total_stock
            alt 0 rows
                O->>DB: ROLLBACK
                O-->>B: 409 SOLD_OUT (backstop)
            else 1 row
                O->>DB: COMMIT
                O-->>B: 202 PENDING_PAYMENT
            end
        end
    end
    loop every 100 ms
        RL->>DB: BEGIN, pg_try_advisory_xact_lock (skip this tick if taken)
        RL->>DB: SELECT ... FROM outbox WHERE published_at IS NULL<br/>ORDER BY id LIMIT 100
        RL->>K: send batch, wait for acks
        RL->>DB: UPDATE outbox SET published_at = now(), COMMIT
    end
```

**Why the outbox?** Writing the order and then sending to Redpanda is a *dual write*: if the process dies between the two, the order exists and the event is lost (or the event is sent and the order rolled back). Writing the event into a table in the **same transaction** makes both happen or neither. The relay publishes later and may publish twice after a crash, which is fine because consumers are idempotent (§9.4).

**What if the inventory checkout call succeeds but the transaction fails?** The hold sits in `CHECKING_OUT` until its 5 min expiry, then the sweeper releases it. No unit is lost; it is just unavailable for up to 5 minutes. A metric counts these (`flashsale_orphaned_checkouts_total`).

**What if the unique constraint fires?** `(sale_id, buyer_id)` violation means the buyer already has an order: answer `409 ALREADY_ORDERED` and roll back (capacity is untouched because the whole transaction rolls back). `reservation_id` violation means a retry slipped past the idempotency table: answer with the existing order.

**Relay ordering.** Only one relay per service publishes at a time. Each tick takes a PostgreSQL advisory lock inside its transaction (`pg_try_advisory_xact_lock`); if another instance has it, the tick does nothing. Postgres frees the lock when the transaction or connection ends, so a crashed relay never blocks the next one. `FOR UPDATE SKIP LOCKED` was rejected because two relays could then take different batches, and the one with the later event of an order could publish first. With one relay, events of one order are published in the order they were written, and the producer keeps that order with `enable.idempotence=true` and `max.in.flight.requests.per.connection ≤ 5` (ADR-014).

**Outbox cleanup.** A daily job deletes published rows older than 3 days. During a demo the table stays small.

### 7.5 Payment success

1. payment consumes `OrderPlaced`. In one transaction: `INSERT INTO inbox(event_id)`; on conflict, skip (duplicate). `INSERT INTO payments (order_id UNIQUE, status PENDING)`.
2. After commit, call fake-psp with the payment id as the idempotency key, wrapped in TimeLimiter, Retry, CircuitBreaker and Bulkhead.
3. On `CAPTURED`: one transaction sets `payments.status = SUCCEEDED` and writes `PaymentSucceeded` to the outbox.
4. orders consumes `PaymentSucceeded`: inbox insert, `UPDATE orders SET status = 'CONFIRMED' WHERE id = ? AND status = 'PENDING_PAYMENT'`, outbox `OrderConfirmed`.
5. inventory consumes `OrderConfirmed`: runs `commit.lua`. The unit is now permanently sold.

### 7.6 Payment failure and compensation (saga)

```mermaid
sequenceDiagram
    autonumber
    participant K as Redpanda
    participant P as payment
    participant F as fake-psp
    participant O as orders
    participant I as inventory
    participant R as Redis

    K--)P: OrderPlaced
    P->>F: charge
    F-->>P: 402 DECLINED
    P->>P: TX: payments FAILED, outbox PaymentFailed
    P--)K: PaymentFailed
    K--)O: PaymentFailed
    O->>O: TX: order CANCELLED,<br/>sale_capacity.committed - 1,<br/>outbox OrderCancelled
    O--)K: OrderCancelled
    K--)I: OrderCancelled
    I->>R: release.lua: RELEASED, stock + 1
    Note over I,R: The unit is back on sale.<br/>waiting-room sees StockLevelChanged<br/>and admits one more buyer.
```

Each step is a **local transaction** in one service. The compensating steps (cancel the order, free the capacity, return the stock) are themselves idempotent: `release.lua` changes stock only if the hold is still `HELD` or `CHECKING_OUT`, and the order update has `WHERE status = 'PENDING_PAYMENT'`.

**Why choreography and not an orchestrator?** The saga has three steps and one compensation path. Each service already reacts to a natural fact ("payment failed"). An orchestrator would add a fourth component that knows everyone. ADR-007 records the choice and when we would switch (more than about five steps, or branching business rules).

### 7.7 Hold expiry

```mermaid
sequenceDiagram
    autonumber
    participant S as Expiry sweeper (inventory leader)
    participant R as Redis
    participant K as Redpanda
    participant W as waiting-room

    loop every 500 ms
        S->>R: EVALSHA sweep.lua (now, limit 200)
        R-->>S: released reservation ids
        S--)K: HoldExpired per id, StockLevelChanged (coalesced)
    end
    K--)W: StockLevelChanged
    W->>W: admission loop admits more buyers
```

Edge cases:

- **Expiry races checkout.** Both run as Lua scripts, so Redis executes one fully before the other. Either checkout wins (state becomes `CHECKING_OUT`, sweeper skips it because the zset score moved) or the sweeper wins (state `RELEASED`, checkout answers `HOLD_EXPIRED`).
- **A `CHECKING_OUT` hold expires while payment is still retrying** (for example Redpanda was down for 6 minutes). The unit returns to Redis stock, but `sale_capacity.committed` in Postgres still counts the pending order. If Redis now lets another buyer reserve that unit, their checkout hits the backstop and gets `SOLD_OUT`. **I1 holds.** If the payment later succeeds, `commit.lua` takes the late path (§6.3) and corrects Redis.

### 7.8 Sale start, sold out, end and reset

1. **Start a run.** sale-control takes the global lock `SET fs:ctl:active-run <runId> NX EX 900`. If it fails, `409 RUN_IN_PROGRESS`; if a cooldown key exists, `429 COOLDOWN`.
2. It inserts the sale (`SCHEDULED`) and writes `SaleArmed` to its outbox. inventory loads stock into Redis (`SET stock N NX`), orders inserts the `sale_capacity` row with stock and price (`ON CONFLICT DO NOTHING`), waiting-room prepares its keys. sale-control then polls `GET /internal/v1/sales/{saleId}/readiness` on all three every 200 ms. If one is not ready within 10 s, the run fails and the lock is freed. (Phase 1: synchronous REST calls instead of events and polling.)
3. When all three are ready, sale-control publishes `SaleStarted` and calls the load simulator.
4. When no unit is free, waiting-room pauses admission and tells everyone in line that all units are held. Returned units are sold to the next buyers. When `StockLevelChanged` shows `committed ≥ total`, the sale is sold out and waiting-room tells everyone still in line.
5. The run ends when the sale is sold out, or after 3 minutes, whichever comes first. sale-control publishes `SaleEnded`, freezes the final report and sets the cooldown key (`EX 30`).
6. After 2 more minutes (time for visitors to look at the result), sale-control publishes `SaleReset`. Each service deletes its keys for that sale (`SCAN` with the `{saleId}` pattern, never `KEYS`) and marks rows as archived. The final report row stays so the dashboard can show "last run: 500 sold, 0 oversold".

---

## 8. Data model

### 8.1 PostgreSQL

One PostgreSQL instance, **one schema and one database user per service** (ADR-009). A service's user has rights only on its own schema. Migrations live in each service under `src/main/resources/db/migration` and run with Flyway at startup.

```mermaid
erDiagram
    SALE_CAPACITY ||--o{ ORDERS : "caps"
    ORDERS ||--o| IDEMPOTENCY_KEYS : "answers"
    SALE_CAPACITY {
        uuid sale_id PK
        int total_stock
        int committed
        bigint price_minor
        char3 currency
        timestamptz created_at
    }
    ORDERS {
        uuid id PK
        uuid sale_id FK
        uuid buyer_id
        uuid reservation_id UK
        text status
        bigint amount_minor
        char3 currency
        text failure_reason
        timestamptz created_at
        timestamptz updated_at
        int version
    }
    IDEMPOTENCY_KEYS {
        uuid buyer_id PK
        text key PK
        text request_hash
        int response_status
        jsonb response_body
        timestamptz created_at
    }
    OUTBOX {
        bigserial id PK
        uuid event_id UK
        text topic
        text event_key
        text type
        jsonb payload
        timestamptz created_at
        timestamptz published_at
    }
    INBOX {
        uuid event_id PK
        text consumer PK
        timestamptz processed_at
    }
```

**Schema `orders`.**

```sql
create table sale_capacity (
    sale_id      uuid primary key,
    total_stock  int  not null check (total_stock > 0),
    committed    int  not null default 0,
    price_minor  bigint  not null check (price_minor >= 0),
    currency     char(3) not null,
    created_at   timestamptz not null default now(),
    constraint committed_within_stock check (committed between 0 and total_stock)
);

create table orders (
    id              uuid primary key,
    sale_id         uuid not null references sale_capacity (sale_id),
    buyer_id        uuid not null,
    reservation_id  uuid not null,
    status          text not null check (status in ('PENDING_PAYMENT', 'CONFIRMED', 'CANCELLED')),
    amount_minor    bigint not null check (amount_minor >= 0),
    currency        char(3) not null,
    failure_reason  text,
    created_at      timestamptz not null default now(),
    updated_at      timestamptz not null default now(),
    version         int not null default 0,
    constraint uq_orders_reservation unique (reservation_id)
);

-- one active order per buyer per sale; a cancelled order does not block a new attempt
create unique index uq_orders_active_buyer
    on orders (sale_id, buyer_id)
    where status in ('PENDING_PAYMENT', 'CONFIRMED');

create index ix_orders_sale_status on orders (sale_id, status);

create table idempotency_keys (
    buyer_id         uuid not null,
    key              text not null,
    request_hash     text not null,
    response_status  int not null,
    response_body    jsonb not null,
    created_at       timestamptz not null default now(),
    primary key (buyer_id, key)  -- two buyers may pick the same key
);

create table outbox (
    id            bigserial primary key,
    event_id      uuid not null unique,
    topic         text not null,
    event_key     text not null,
    type          text not null,
    payload       jsonb not null,
    created_at    timestamptz not null default now(),
    published_at  timestamptz
);
create index ix_outbox_unpublished on outbox (id) where published_at is null;

create table inbox (
    event_id      uuid not null,
    consumer      text not null,
    processed_at  timestamptz not null default now(),
    primary key (event_id, consumer)
);
```

Two constraints carry the backstop: the **conditional update** (`committed < total_stock`) refuses the extra order in normal operation, and the **check constraint** (`committed between 0 and total_stock`) makes it impossible even if someone writes a buggy update later. The partial unique index enforces I2 in the database.

**Schema `payment`.** `payments (id uuid pk, order_id uuid unique, amount_minor, currency, status in (PENDING, SUCCEEDED, FAILED), attempts int, last_error text, psp_charge_id text, created_at, updated_at)`, plus its own `outbox` and `inbox` with the same shape as above.

**Schema `sale_control`.** `sales (id, product_name, price_minor, total_stock, per_buyer_limit, starts_at, ends_at, status, protected bool, created_at)`, `runs (id, sale_id, started_by_ip_hash, buyers_requested, status, started_at, ended_at)`, `run_reports (run_id pk, sold, oversold, duplicate_buyers, holds_expired, payments_failed, p50_ms, p99_ms, peak_queue, json_detail)`, plus `outbox`.

**Schema `sandbox`.** Used only by unprotected runs (§12.4): `naive_stock (sale_id pk, remaining int)` with **no check constraint**, and `naive_orders (id, sale_id, buyer_id, created_at)` with **no unique constraints**. Nothing in the protected path reads or writes this schema; an ArchUnit test enforces it.

**Money.** Amounts are stored as `bigint` minor units (kuruş) with a currency code. Never `double`.

**Ids.** UUIDv7 everywhere (time-ordered, so index inserts stay local and ids sort by creation time). Generated in Java.

### 8.2 Redis

All keys start with `fs:<owner>:` and contain the sale id in braces `{saleId}` (Redis Cluster hash tag). Redis runs with `appendonly yes`, `appendfsync everysec` and `maxmemory-policy noeviction` (we would rather get an error than silently lose a stock key).

| Key | Type | Owner | Content | Expiry |
|---|---|---|---|---|
| `fs:wr:{saleId}:state` | string | waiting-room | `OPEN`, `SOLD_OUT` or `CLOSED`; missing means the sale is unknown | Cleared on reset |
| `fs:wr:{saleId}:seq` | string | waiting-room | Join sequence counter | Cleared on reset |
| `fs:wr:{saleId}:queue` | zset | waiting-room | member `buyerId`, score `seq`. Being a member is the ticket, so joining twice is harmless | Cleared on reset |
| `fs:wr:{saleId}:admitted:{buyerId}` | hash | waiting-room | `jti`, `expiresAt`. Valid until `expiresAt`; kept longer so status can say `ADMISSION_EXPIRED` | 10 min |
| `fs:wr:{saleId}:leader` | string | waiting-room | Instance id holding the admission loop | 1 s, renewed |
| `fs:wr:{saleId}:unused` | zset | waiting-room | Buyers with an admission who have not reserved yet: member `buyerId`, score `expiresAtMs` | Cleared on reset |
| `fs:wr:{saleId}:loop` | hash | waiting-room | What the admission loop remembers: `credit`, `creditAt`, `allUnitsHeld`, `buyersPerSecond` | Cleared on reset |
| `fs:wr:{saleId}:recent:{second}` | string | waiting-room | Buyers who could have been let in during that second | 10 s |
| `fs:wr:sales` | set | waiting-room | Every open sale, for the admission loop. The only waiting-room key without `{saleId}` | Sale removed once it has ended |
| `fs:wr:{saleId}:stats` | hash | waiting-room | joined, admitted, left | Cleared on reset |
| `fs:inv:{saleId}:stock` | string (int) | inventory | Units available right now | Cleared on reset |
| `fs:inv:{saleId}:total` | string (int) | inventory | Total units | Cleared on reset |
| `fs:inv:{saleId}:hold:{reservationId}` | hash | inventory | `state`, `buyerId`, `createdAt`, `expiresAt` | None while active, or its unit could never return to stock; 1 h once committed or released |
| `fs:inv:{saleId}:buyer:{buyerId}` | string | inventory | Active `reservationId` of the buyer | Deleted on release |
| `fs:inv:{saleId}:expiry` | zset | inventory | member `reservationId`, score `expiresAtMs` | Cleared on reset |
| `fs:inv:{saleId}:committed` | string (int) | inventory | Units committed by confirmed orders | Cleared on reset |
| `fs:inv:{saleId}:drift` | string (int) | inventory | Units sold to a late confirmation while no stock was left (should stay 0; paid back by the next release) | Cleared on reset |
| `fs:inv:{saleId}:jti:{jti}` | string | inventory | Burned admission token | 120 s |
| `fs:inv:{saleId}:idem:{buyerId}:{key}` | string | inventory | Stored reservation result: `reservationId`, `expiresAt` | 1 h |
| `fs:inv:{saleId}:sweeper` | string | inventory | Sweeper leader lock | 1 s, renewed |
| `fs:inv:sales` | set | inventory | Every loaded sale, for the sweeper. The only inventory key without `{saleId}` | Sale removed on reset |
| `fs:gw:rl:ip:{ip}` | Bucket4j state | gateway | Per-IP bucket | Managed by Bucket4j |
| `fs:gw:rl:sim`, `fs:gw:rl:loadtest` | Bucket4j state | gateway | Shared buckets for the simulator and load tests | Managed by Bucket4j |
| `fs:gw:rl:buyer:{buyerId}` | Bucket4j state | gateway | Per-buyer bucket | Managed by Bucket4j |
| `fs:ctl:active-run` | string | sale-control | Current `runId` | 15 min |
| `fs:ctl:cooldown` | string | sale-control | Present while resting | 30 s |
| `fs:ctl:runs:ip:{ipHash}` | string (int) | sale-control | Runs started from this IP | 10 min |

**Memory estimate for one run** (3,000 buyers, 500 units): queue ≈ 3,000 × ~100 B ≈ 0.3 MB; holds ≈ 500 × ~300 B ≈ 0.15 MB; idempotency and jti keys ≈ 3,000 × ~150 B ≈ 0.5 MB; rate limit buckets ≈ a few MB. Redis with a 256 MB limit has huge headroom.

### 8.3 State machines

```mermaid
stateDiagram-v2
    direction LR
    state "Hold (Redis)" as H {
        [*] --> HELD: reserve.lua
        HELD --> CHECKING_OUT: checkout.lua
        HELD --> RELEASED: expiry / buyer cancels
        CHECKING_OUT --> COMMITTED: OrderConfirmed
        CHECKING_OUT --> RELEASED: OrderCancelled / expiry
        RELEASED --> COMMITTED: late OrderConfirmed<br/>(re-takes stock, or drift+1)
    }
```

```mermaid
stateDiagram-v2
    direction LR
    state "Order (Postgres)" as Ord {
        [*] --> PENDING_PAYMENT: checkout
        PENDING_PAYMENT --> CONFIRMED: PaymentSucceeded
        PENDING_PAYMENT --> CANCELLED: PaymentFailed
    }
```

Transitions are written as conditional updates (`WHERE status = <expected>`), so a duplicate or out-of-order event changes nothing.

---

## 9. Consistency and concurrency: why oversell is impossible

This section is the heart of the project and the part interviewers will push on. It argues from first principles.

### 9.1 The naive race

```
Thread A: SELECT remaining FROM stock  -> 1
Thread B: SELECT remaining FROM stock  -> 1
Thread A: remaining > 0, so UPDATE stock SET remaining = 0; INSERT order
Thread B: remaining > 0, so UPDATE stock SET remaining = 0; INSERT order   <- oversold
```

The bug is that the **check** and the **act** are two separate steps, and another thread can run between them. Every fix below makes check-and-act one indivisible step, at a different layer.

### 9.2 Layer 1: the Redis gate (fast path)

Redis runs Lua scripts **one at a time on a single thread**: while `reserve.lua` runs, no other command touches any key. So "read stock, compare with zero, decrement, record the hold" is atomic. Two buyers can never both see `stock = 1` and both decrement, because the second script only starts after the first has finished and stock is already 0.

Why not `DECR` alone and check for a negative result? It works for the count, but we also need "this buyer has no hold yet" and "record the hold and its expiry" in the same step. A script keeps all of it atomic and still costs one round trip.

**Cost.** One script call is well under a millisecond inside Redis. Redis is single-threaded, so the gate is a serial point; at our scale (hundreds of reservations a second) that is far below its capacity of tens of thousands of simple operations a second.

### 9.3 Layer 2: the Postgres backstop (authoritative)

Redis is fast but its durability is weaker: with `appendfsync everysec`, a crash can lose up to about one second of writes, and a bug in a script or a manual `SET` could corrupt the count. So Redis is the **gate**, not the **truth**. The truth is the `orders` schema:

```sql
UPDATE sale_capacity
   SET committed = committed + 1
 WHERE sale_id = :saleId
   AND committed < total_stock;
```

PostgreSQL takes a row lock on the `sale_capacity` row for this update. A second transaction trying the same update **waits** for the first to commit, then re-evaluates the `WHERE` clause against the new value (this is how `READ COMMITTED` handles concurrent updates to the same row). If the first made `committed = total_stock`, the second updates zero rows and the order is refused. The `CHECK (committed between 0 and total_stock)` makes it impossible to exceed the limit even with a different, buggy statement.

**Isn't one hot row a bottleneck?** Yes, by design it serialises checkouts per sale. But only buyers who already passed the Redis gate get here, which is at most `total_stock` plus a few, and each transaction holds the lock for a few milliseconds. 500 checkouts × ~3 ms ≈ 1.5 s of lock time spread over the sale. If this ever became the limit, we would shard the counter into N rows (`sale_capacity_shard (sale_id, shard, capacity, committed)`) with capacity split between them; the design notes this as a known evolution (§19).

### 9.4 Idempotency and duplicate delivery

| Where | Mechanism | Protects against |
|---|---|---|
| Client → inventory | `Idempotency-Key`, scoped to the buyer, stored by `reserve.lua` | Buyer double-click, client retry after timeout |
| Client → orders | `idempotency_keys` table written in the order transaction | Same as above, for checkout |
| Admission token | `jti` burned inside `reserve.lua`, in the same step as the hold | Replaying a token to reserve twice |
| Buyer → sale | `fs:inv:{saleId}:buyer:{buyerId}` and partial unique index | One buyer, many tabs or scripts |
| Outbox relay → Redpanda | Kafka idempotent producer, plus at-least-once relay | Lost events; duplicates are handled downstream |
| Redpanda → orders, payment | `inbox (event_id, consumer)` insert in the same transaction as the effect | Redelivery after rebalance or relay re-send |
| Redpanda → inventory, waiting-room | No database, so no inbox: Lua state checks, and stock messages older than the last one are ignored | Same as above |
| State transitions | `WHERE status = <expected>` and Lua state checks | Out-of-order or duplicate events |
| payment → fake-psp | PSP idempotency key = payment id | Retry after timeout charging twice |

Delivery is **at-least-once** everywhere; the **effect** is exactly-once because every consumer is idempotent. We do not use Kafka transactions: the outbox plus inbox pattern is simpler to explain and test, and it works across Postgres and Redpanda, which Kafka transactions cannot span.

### 9.5 Redis drift and how it heals

Redis can disagree with Postgres in three known ways. None can cause oversell, because the backstop refuses anything beyond `total_stock`.

| Drift | Cause | Effect | Healing |
|---|---|---|---|
| Redis stock **too high** | Lost writes after a Redis crash; a hold released by expiry whose order later confirmed | Redis admits a buyer for a unit that does not exist; their checkout gets `SOLD_OUT` from the backstop (bad experience, not oversell) | `commit.lua` late path takes the unit back, or counts it in `drift` so the next release pays it back; stock rebuild (below) |
| Redis stock **too low** | Inventory crashed after a hold was written but the buyer never got the answer | One unit stays unsold until its hold expires (≤ 60 s) | Sweeper releases it |
| Orphaned `CHECKING_OUT` | Inventory checkout succeeded, orders transaction failed | Unit blocked for ≤ 5 min | Sweeper releases it |

**Recovery after Redis data loss.** On startup and on demand, inventory can rebuild a sale's stock: `stock = total_stock − committed (from the orders internal stats API) − count of live holds in Redis`. During a live sale the dashboard shows a yellow "recovering" state while this runs, and admission pauses.

### 9.6 Concurrency inside the JVM

- **Virtual threads move the bottleneck to pools.** With virtual threads, 5,000 concurrent requests cost little memory, but they still share a Hikari pool (default size 10, we use 20) and a Lettuce connection. Without limits, thousands of virtual threads queue on the pool and time out together. Each service therefore puts a **semaphore bulkhead** in front of database and PSP calls, sized just above the pool, and fails fast with `503` plus `Retry-After` when it is full. This is the most important virtual-thread lesson in the project. Calls to Redis are limited too, although they share one connection: with hundreds of them at once, each gets so little processor time that all of them pass the 200 ms timeout together.
- **Loading a class holds the carrier thread.** A virtual thread that waits for a lock while it loads a class cannot make room for others. The server has two processors, so two such threads stop everything. This happened: Spring checked the Lua files for changes on every call and held the lock of the jar file while doing so, and right after a start the waiting room stopped forever. Lua scripts are therefore read once (`RedisScripts.load`), and an ArchUnit rule forbids the other way.
- **No shared mutable state in singletons.** Services are stateless; all shared state is in Redis or Postgres.
- **Locks.** Java 25 no longer pins a virtual thread to its carrier inside `synchronized` (JEP 491, delivered in Java 24), so `synchronized` is acceptable, but we prefer no locks at all in request paths. Leader election uses Redis locks with short leases, not JVM locks.
- **Clocks.** All expiry times are computed by the service in UTC milliseconds from an injectable `Clock`, so tests can control time. Redis `TIME` is not used inside scripts to keep them deterministic and testable.

### 9.7 What we deliberately do not guarantee

- **Strict global fairness across retries.** A buyer whose admission expires goes to the back of the line.
- **Exactly 500 sales in every run.** Returned units go back on sale until every unit is committed, but a run also ends after 3 minutes. If units come back too late, or the line is empty, the sale ends with fewer than 500 sold.
- **Ordering across different orders.** Only events of one order are ordered.

---

## 10. Failure modes

| # | Failure | Detection | Behaviour | Invariants |
|---|---|---|---|---|
| FM1 | **Redis down** | Lettuce errors, Resilience4j circuit breaker on Redis calls opens | Queue join and reserve answer `503 STOCK_UNAVAILABLE` (fail closed). Checkout of existing holds also fails (cannot verify the hold). Dashboard shows red. Readiness probe of waiting-room and inventory turns `DOWN` so k3s stops routing to them. | Safe: nothing is sold without the gate. |
| FM2 | **Redis restarts and loses ≤ 1 s** | Startup check compares `fs:inv:{saleId}:total` presence and runs stock rebuild | Admission paused while rebuilding (§9.5). | Backstop refuses any extra order. |
| FM3 | **Postgres down** | Hikari and socket timeouts (2 s, 5 s), health check | Checkout answers `503 ORDERS_UNAVAILABLE`; reservations still work but holds expire unused. Consumers stop committing offsets, so events are not lost. Outbox relay pauses. | Safe: no order without a committed transaction. |
| FM4 | **Redpanda down** | Producer send failures, consumer lag metric | Checkout still works (outbox fills). Payments and confirmations wait. Holds in `CHECKING_OUT` may expire after 5 min; see §7.7. When Redpanda returns, the relay drains the outbox in order. | Safe; worst case some buyers see `SOLD_OUT` at checkout. |
| FM5 | **Duplicate event** | Inbox primary key conflict | Ignored and acknowledged. | I4 holds. |
| FM6 | **Poison event** (cannot be parsed or always fails) | Spring Kafka `DefaultErrorHandler` with 5 retries and backoff | Sent to `<topic>.dlt` with the exception in headers; metric `flashsale_dlt_messages_total` alerts. Partition continues. | The stuck order's hold expires and its unit returns. |
| FM7 | **PSP slow or failing** | TimeLimiter, Retry, CircuitBreaker | Retries, then scheduled retries, then `PaymentFailed` with `PSP_UNAVAILABLE`, which runs compensation. | I1 and I5 hold. |
| FM8 | **Payment timeout but the PSP actually charged** | PSP idempotency key | A retry with the same key returns the original `CAPTURED`, so no double charge and the order confirms. | Correct outcome. |
| FM9 | **Service pod crash mid-request** | k3s restarts it; liveness probe | In-flight request fails; client retries with the same idempotency key and gets the same result. Leader locks expire within 1 s and another replica takes over (when there are replicas). | Idempotency keeps effects single. |
| FM10 | **Outbox relay crash after send, before marking published** | — | Events re-sent after restart. | Consumers drop duplicates. |
| FM11 | **Clock skew between pods** | All pods on one node in the free deployment | Expiry uses the inventory pod's clock only; tokens allow 2 s of skew. | — |
| FM12 | **Admission loop leader dies** | Lock lease expires after 1 s | Another replica takes the lock; with one replica, k3s restarts the pod and the loop resumes. Buyers wait a few seconds longer. | — |
| FM13 | **Too much demo load** | Simulator caps, gateway buckets, bulkheads | Excess is shed with `429` or `503` early, not after doing work. | — |
| FM14 | **Free VM reclaimed or rebooted** | Uptime check (GitHub Actions cron or a free monitor) | Terraform recreates the VM; Helm reinstalls; sale-control starts fresh. Demo video in the README covers the gap. | Demo data is disposable by design. |

**Resilience4j settings summary.**

| Client | TimeLimiter | Retry | CircuitBreaker | Bulkhead |
|---|---|---|---|---|
| gateway → any service | 2 s to connect, 10 s for the answer, 11 min for live streams | none | P4-5 | P4-5 |
| orders → inventory checkout | 300 ms | none (client retries with same key) | 50% over 50 calls, open 5 s | 100 |
| any service → Redis | 200 ms (Lettuce command timeout); commands are rejected, not queued, while disconnected | none in request path | 50% over 100 calls, open 3 s | 32 per service instance, waiting up to 1 s for a turn |
| payment → fake-psp | 2 s | 3 attempts, 200 → 800 ms with jitter | 50% over 20 calls, open 10 s | 50 |
| waiting-room → inventory stock (Phase 1) | 200 ms | None; the next round asks again after 100 ms | 50% over 20 calls | — |

---

## 11. Rate limiting and bot protection

A flash sale attracts scripts. We cannot stop a determined attacker on a free server, but we can make the cheap attacks fail early and keep the demo usable for everyone.

### 11.1 Layers

| Layer | Where | Rule |
|---|---|---|
| Per IP | gateway, Bucket4j | 20 requests/s, burst 40, on all `/api/v1/**` |
| Per buyer | gateway, Bucket4j | 5 requests/s, burst 10, keyed by verified `buyerId` |
| Queue join | gateway | 1 join per buyer per sale (also idempotent in waiting-room) |
| Reservation | inventory | Requires a valid, unused admission token; 1 hold per buyer |
| Checkout | orders | 1 active order per buyer (partial unique index) |
| Demo runs | sale-control | Max 5 runs per IP hash per 10 min; one run at a time; 30 s cooldown |
| Load test | gateway | Off by default. With the load-test key: a bucket of 1,500 req/s replaces the per-IP limit; all other checks stay |
| Simulator | gateway + simulator | Internal-only key; own bucket of 400 req/s total; max 3,000 buyers |
| Payload size | gateway (P1-9) | Bodies over 4 KB rejected |

Buckets are stored in Redis through Bucket4j's Redis integration (Lettuce based proxy manager), so limits hold across gateway replicas. Rejected requests get `429 RATE_LIMITED` with `Retry-After` and are counted in `flashsale_rate_limited_total{route,reason}`.

### 11.2 Why the queue is the main bot defence

Refreshing does not help: joining is idempotent, so a refresh keeps the same place. Opening many tabs does not help: they share one cookie and one `buyerId`. Clearing cookies creates a new buyer, but every new buyer goes to the **back** of the line and is limited per IP. Skipping the queue does not work: inventory requires a signed token that only the admission loop issues.

### 11.3 Optional hardening (stretch goals, not in the first version)

- A small proof-of-work on queue join (the browser solves a hash puzzle of about 200 ms), which costs nothing for a person and adds up for a bot farm.
- Cloudflare Turnstile on the "Start a flash sale" button.
- Per-ASN limits.

---

## 12. The demo experience

The demo is what a recruiter sees in the 90 seconds they give the project. It is designed as a product.

### 12.1 Landing page

One page served by sale-control (`/`), built with Thymeleaf, HTMX and its SSE extension, plus one small charting library from a CDN (uPlot or Chart.js). Sections, top to bottom:

1. **Header:** "Flash Sale Engine: 3,000 buyers, 500 items, 0 oversold." Links to GitHub, the design doc and the demo video.
2. **Control panel:** a big **Start a flash sale** button, a **Protections ON/OFF** switch (with a one-line warning when off), and a crowd size slider (500 to 3,000).
3. **Join the crowd:** after a run starts, a **Join the queue** button. The visitor sees "You're #1,284 in line, about 9 s", then "It's your turn!" with a **Buy** button and a 60 s countdown, then their order status. While no unit is free they see "All units are held. If one comes back, the next in line gets it."
4. **Live dashboard:** stock remaining (big number and bar), queue length, admitted per second, reservations per second, orders per second, payment success/failure, p99 latency, and two counters that turn red when not zero: **Oversold** and **Duplicate buyers**.
5. **Event log:** a scrolling list of notable events ("Payment failed for order …, unit returned to stock", "Sold out at 12:00:21.4").
6. **Last run report:** a summary card that stays after reset.
7. **How it works:** the architecture diagram and five short paragraphs linking to sections of this document.

### 12.2 Live dashboard feed

sale-control publishes one SSE `stats` event every 500 ms. It builds the event from:

- service internal stats endpoints (`/internal/v1/sales/{saleId}/stats`), called in parallel on virtual threads with a 200 ms timeout each;
- the reconciler's latest `oversold` and `duplicateBuyers`;
- a rolling window of rates computed from counter deltas.

It does **not** query Prometheus, so the dashboard keeps working if the observability stack is down or trimmed for memory. A single producer builds each event and fans it out to all connected browsers, so 50 viewers cost the same backend work as one.

```json
{
  "runId": "…", "saleId": "…", "mode": "PROTECTED", "phase": "LIVE",
  "stock": { "total": 500, "remaining": 137, "held": 41, "committed": 322 },
  "queue": { "length": 1204, "admittedPerSec": 148.0 },
  "rates": { "reservationsPerSec": 96.5, "ordersPerSec": 81.0 },
  "payments": { "succeeded": 297, "failed": 25, "pending": 18 },
  "latencyMs": { "reserveP99": 41, "checkoutP99": 88 },
  "safety": { "oversold": 0, "duplicateBuyers": 0 },
  "elapsedMs": 14250
}
```

### 12.3 Join the crowd

A visitor who presses **Join the queue** goes through exactly the same path as the simulated buyers. Their cookie gives them a `buyerId`. The page opens the waiting-room SSE stream and shows their position live. When admitted, the page shows a **Buy** button; pressing it calls reserve and then checkout. The fake PSP can decline them too, which shows the compensation flow from the inside ("Your payment was declined and the item went back on sale").

### 12.4 Break it on purpose: the unprotected run

When **Protections OFF** is selected, the next run is an **unprotected run**:

- sale-control creates a **sandbox sale**. The simulator sends buyers to `POST /api/v1/demo/naive/{saleId}/buy`, a route served by sale-control's `naive` package.
- That endpoint does what a junior implementation would do: `SELECT remaining FROM sandbox.naive_stock`, sleeps a random 5–30 ms to imitate business logic, then `UPDATE … SET remaining = :valueReadEarlier - 1` and `INSERT INTO sandbox.naive_orders`. No queue, no lock, no constraint.
- The dashboard shows the same widgets, fed from the sandbox tables, and the **Oversold** counter climbs (typically to dozens or hundreds with 3,000 buyers).
- The run report shows the protected and unprotected results side by side when both exist.

This path is **separate code with separate tables**. The protected services do not have an "unsafe" flag, and there is no configuration that can turn off the Redis gate or the backstop in the real path. An ArchUnit rule fails the build if any class outside `…salecontrol.naive` touches the `sandbox` schema, and if the `naive` package is referenced from any other service (ADR-011).

### 12.5 Caps and auto reset

| Limit | Default | Why |
|---|---|---|
| Buyers per run | 3,000 | Fits the CPU budget with margin |
| Ramp time | 20 s minimum | Keeps it a spike but not a single-millisecond stampede that only measures the network |
| Units per run | 500 | Enough to see the numbers move |
| Runs at a time | 1 | One visitor cannot stack runs |
| Run length | 3 min max | A forgotten run cannot hold the system |
| Result display before reset | 2 min | Time to look at the outcome |
| Cooldown between runs | 30 s | Lets JVMs and Redis settle |
| Runs per IP | 5 per 10 min | Fair use |

When a visitor arrives while a run is in progress, they see it live and can join the crowd; the start button shows "Next run in 1:12".

### 12.6 Demo video and screenshots

The README embeds a 60–90 s video (recorded with OBS) showing: a protected run with 0 oversold, joining the queue, a declined payment returning stock, an unprotected run overselling, and Grafana during the spike. This covers the case where the live link is asleep or the VM is being recreated.

---

## 13. Observability

### 13.1 Stack

| Part | Role | Memory budget |
|---|---|---|
| Micrometer (in each service) | Metrics API, Prometheus endpoint | — |
| OpenTelemetry (Spring Boot's OpenTelemetry starter) | Traces, exported over OTLP; trace ids in logs | — |
| OpenTelemetry Collector | Receives OTLP, batches, forwards traces to Tempo | 128 MB |
| Prometheus | Scrapes `/actuator/prometheus` every 5 s, 24 h retention | 512 MB |
| Tempo | Trace storage, local disk, 24 h retention | 256 MB |
| Grafana | Dashboards, anonymous read-only access for the public demo | 192 MB |
| Logs | Structured JSON to stdout; `kubectl logs` and k3s log rotation. Loki is optional (adds about 300 MB). | — |

Trace context flows over HTTP automatically and over Redpanda through the `traceparent` field in the event envelope and Kafka headers, so a trace shows the whole saga: reserve → checkout → outbox → payment → confirm.

### 13.2 Key metrics

All custom metrics start with `flashsale_` and carry `sale_id` only where the number of sales is bounded (one run at a time, reset clears them).

| Metric | Type | Labels | Meaning |
|---|---|---|---|
| `flashsale_queue_length` | gauge | — | Buyers waiting |
| `flashsale_queue_joins_total` | counter | `result` | Joins, by outcome |
| `flashsale_admissions_total` | counter | — | Tokens issued |
| `flashsale_reservations_total` | counter | `result` (`held`, `all_held`, `sold_out`, `already_reserved`, `not_admitted`, `error`) | Reservation attempts |
| `flashsale_stock_remaining` | gauge | — | Redis stock |
| `flashsale_holds_active` | gauge | `state` | Holds by state |
| `flashsale_holds_expired_total` | counter | — | Released by the sweeper |
| `flashsale_orders_total` | counter | `status` | Order transitions |
| `flashsale_backstop_rejections_total` | counter | — | Checkouts refused by Postgres (Redis was too generous) |
| `flashsale_oversold_units` | gauge | `mode` | From the reconciler; **must be 0 in `protected` mode** |
| `flashsale_duplicate_buyers` | gauge | `mode` | From the reconciler |
| `flashsale_inventory_drift` | gauge | — | Late commits without stock |
| `flashsale_outbox_pending` | gauge | `service` | Unpublished outbox rows |
| `flashsale_outbox_lag_seconds` | gauge | `service` | Age of the oldest unpublished row |
| `flashsale_payments_total` | counter | `outcome` | PSP results |
| `flashsale_dlt_messages_total` | counter | `topic` | Dead-lettered events |
| `flashsale_rate_limited_total` | counter | `route`, `reason` | 429s |
| `flashsale_bulkhead_rejections_total` | counter | `name` | Load shed |
| `http_server_requests_seconds` | histogram | standard | Latency per route (percentile histograms on) |
| `resilience4j_*`, `kafka_consumer_*`, `hikaricp_*`, `jvm_*` | standard | standard | From Micrometer binders |

### 13.3 Grafana dashboards (provisioned from `deploy/grafana/`)

1. **Sale overview:** the dashboard numbers plus latency heatmaps.
2. **Saga health:** outbox lag, consumer lag per group, DLT count, payment outcomes, order state over time.
3. **JVM and virtual threads:** heap, GC pauses, Hikari pool usage and wait time, bulkhead rejections.
4. **Node budget:** CPU and memory per pod against the §15.2 budget.

### 13.4 Alerts (Prometheus rules, shown in Grafana; no paging)

- `flashsale_oversold_units{mode="protected"} > 0` → **critical**. This should never fire; if it does, it is a bug.
- `flashsale_outbox_lag_seconds > 30` for 1 min → warning.
- `flashsale_dlt_messages_total` increased → warning.
- p99 reserve latency > 150 ms for 2 min during a run → warning.
- Node memory > 85% → warning.

---

## 14. Testing strategy

### 14.1 The pyramid

| Level | Tools | What | Where it runs |
|---|---|---|---|
| Unit | JUnit 6, AssertJ, Mockito (sparingly) | Domain logic: token signing, state transitions, admission math, error mapping | Every build, milliseconds |
| Lua scripts | Testcontainers Redis, JUnit | Every branch of every script, called directly with `EVALSHA` | Every build |
| Slice | `@WebMvcTest`, `@JdbcTest`/`@DataJdbcTest` | Controllers (validation, problem details), repositories (SQL) | Every build |
| Integration | `@SpringBootTest` + Testcontainers (Redis, PostgreSQL, Redpanda) with `@ServiceConnection` | Whole service with real infrastructure | Every build (`verify`) |
| Concurrency | Integration tests with many virtual threads and a `CountDownLatch` start gate | Invariants under contention | Every build |
| Contract | JSON Schema per event in `platform/events`, schema snapshot tests | Producers and consumers agree; no accidental breaking change | Every build |
| Architecture | ArchUnit | Layering, data ownership, sandbox isolation, no field injection | Every build |
| End to end | docker compose up + a JUnit suite that drives the gateway | Full saga across services | CI on pull requests to `main` |
| Load | k6 | Latency, throughput, invariants under spike | Manually and nightly against the deployed VM |
| Chaos | Scripts that kill pods or pause containers mid-run | Failure modes in §10 | Before releases, results in docs |

### 14.2 Concurrency tests (non-negotiable)

Each of these runs in CI and must stay green. They are the proof behind G1.

1. **Race for the last units.** Arm stock = 100. Start 2,000 virtual threads, each with its own buyer and valid token, released at the same instant by a latch. Assert exactly 100 `HELD`, 1,900 `ALL_UNITS_HELD`, `stock = 0`, 100 distinct buyers.
2. **Same buyer, many requests.** One buyer, 50 parallel reserve calls with different idempotency keys. Assert exactly 1 hold.
3. **Same idempotency key, many requests.** 50 parallel calls with one key and one token. Assert one hold, 50 identical responses.
4. **Checkout backstop.** Set Redis stock deliberately higher than `total_stock` (simulating drift), run 300 parallel checkouts against capacity 100. Assert exactly 100 orders and 200 `SOLD_OUT`, and the check constraint never fires an error (the conditional update handles it).
5. **Expiry versus checkout race.** Holds expiring at the same millisecond as their checkout, 1,000 times. Assert every hold ends in exactly one of `CHECKING_OUT` or `RELEASED` and stock is conserved.
6. **Duplicate events.** Publish every saga event twice and in shuffled order per partition key where allowed. Assert final states and stock equal the single-delivery run.
7. **Saga under payment failure.** 30% decline rate, 500 units, 1,000 buyers. Assert `confirmed ≤ 500`, every cancelled order's unit returned, and `stock + held + committed = total + drift` at the end.

Repeated with `@RepeatedTest(20)` in a nightly job to catch rare interleavings.

### 14.3 Testcontainers setup

- A shared `platform/test-support` module with `@TestConfiguration` classes exposing Redis (a `GenericContainer`), `PostgreSQLContainer` and `RedpandaContainer` beans annotated `@ServiceConnection`, so Spring Boot wires connection details automatically. A test imports only the ones it needs.
- Containers are reused within a test JVM (singleton pattern). They ignore `stop()`, because Spring Boot would otherwise stop them when the first test context closes; Testcontainers removes them when the JVM ends. Also, each test cleans its own keys and rows, so the suite stays fast.
- Images are pinned to the same versions as production (Redis 7.x, PostgreSQL 17.x, a pinned Redpanda tag) in one place: `platform/test-support/src/main/resources/test-images.properties`.
- Local development can use Spring Boot's Testcontainers dev-time support (`TestApplication` main classes) or `deploy/docker-compose.yml`.

### 14.4 Architecture rules (ArchUnit)

The rules live in `platform/test-support` (`ArchitectureRules`), and every service runs them in its unit tests. The `sandbox` rule arrives with that code in P3-6, and the event class rule with the first events in P2-1.

- `..domain..` depends on nothing in `org.springframework..`, `..infrastructure..` or `..api..`.
- `..api..` (controllers) does not depend on `..infrastructure..` directly; it goes through `..application..`.
- No class uses field injection (`@Autowired` on fields).
- Only `..infrastructure.redis..` classes use `RedisTemplate`/Lettuce; only `..infrastructure.persistence..` uses `JdbcClient`.
- No class loads a Lua script with `RedisScript.of(Resource)`, see §9.6.
- Only `io.github.akbyk.flashsale.salecontrol.naive..` touches the `sandbox` schema, and nothing outside sale-control depends on it.
- Event classes live only in `platform/events`.
- No service uses classes of another service.

### 14.5 Load tests (k6)

Scripts in `load-tests/k6/`:

| Script | Shape | Pass criteria |
|---|---|---|
| `spike.js` | 0 → 3,000 virtual users in 20 s, each runs the buyer journey once | Error rate < 1% excluding `ALL_UNITS_HELD` and `SOLD_OUT`; reserve p99 < 150 ms; oversold = 0 |
| `queue-burst.js` | 1,000 joins/s for 30 s | Join p99 < 100 ms |
| `soak.js` | 50 buyers/s for 20 min across repeated runs | No memory growth trend; outbox lag < 5 s |
| `unprotected.js` | Same as spike against an unprotected run | Documents the oversold count (expected > 0) |

k6 runs **from outside the VM** (a laptop or a GitHub Actions runner), so it does not steal the server's two cores. It uses the load-test key (§6.1), which the operator enables for the test and disables afterwards. The nightly run needs no key: it only starts a demo run, and the crowd comes from the simulator inside the cluster. Each script ends by calling the run report endpoint and failing the test if `oversold > 0` in protected mode.

**README results table** (filled in Phase 6 with real numbers):

| Scenario | Requests | RPS peak | p50 | p95 | p99 | Errors | Oversold |
|---|---|---|---|---|---|---|---|
| Spike, protected | | | | | | | 0 |
| Spike, unprotected | | | | | | | (count) |
| Queue burst | | | | | | | — |
| Soak 20 min | | | | | | | 0 |

Each row links to the k6 summary JSON and a Grafana screenshot committed under `docs/results/`.

---

## 15. Deployment

### 15.1 Target: Oracle Cloud Always Free

Oracle's Always Free tier (checked on 2026-12-22 at docs.oracle.com, "Always Free Resources") gives, among other things:

- **Ampere A1 compute:** 1,500 OCPU hours and 9,000 GB hours a month, which equals **2 OCPUs and 12 GB RAM** running all month, usable as one VM or split into up to two VMs of 1 OCPU each.
- **Block storage:** 200 GB total for boot and block volumes.
- **Outbound data:** 10 TB a month.
- **One flexible load balancer** at 10 Mbps (not needed; we use the VM's public IP and Traefik).
- **Idle reclamation:** Oracle may reclaim an Always Free instance if, over 7 days, its 95th percentile CPU, network and (for A1) memory use are **all** below 20%. Our stack keeps memory use around 65% at rest, so the memory condition is not met, but check this rule before relying on it.

> **Budget rule for this project:** use all of it as **one** `VM.Standard.A1.Flex` instance with **2 OCPUs and 12 GB RAM**, and size everything to fit with at least 3 GB to spare. Oracle can change these limits, so check the page again before you run Terraform.

The VM runs Ubuntu 24.04 (aarch64) with a 100 GB boot volume. All images must be built for **linux/arm64**.

Practical warnings: Always Free A1 capacity in popular regions is sometimes unavailable when you try to create the instance ("out of host capacity"). Pick the home region carefully at sign-up (it cannot be changed), and retry at quiet hours if needed. Upgrading the account to pay-as-you-go keeps Always Free resources free and is often reported to make capacity easier to get, but then mistakes can cost money: set a budget alert at 1 TL if you do.

### 15.2 Resource budget (2 OCPUs, 12 GB)

| Component | Replicas | CPU request | Memory limit | Notes |
|---|---|---|---|---|
| OS, kubelet, k3s server (with embedded SQLite) | — | 200m | ~700 MB | Measured after install; check with `free -m` |
| Traefik (k3s bundled) | 1 | 50m | 96 MB | Ingress and TLS |
| PostgreSQL 17 | 1 | 200m | 768 MB | `shared_buffers=192MB`, `max_connections=120` |
| Redis 7 | 1 | 100m | 320 MB | `maxmemory 256mb`, AOF everysec |
| Redpanda | 1 | 300m | 1,536 MB | `--smp 1 --memory 1G --reserve-memory 0M --overprovisioned` |
| gateway | 1 | 100m | 512 MB | |
| waiting-room | 1 | 100m | 512 MB | |
| inventory | 1 | 150m | 512 MB | |
| orders | 1 | 100m | 512 MB | |
| payment | 1 | 50m | 448 MB | |
| fake-psp | 1 | 20m | 192 MB | `-Xmx96m` |
| sale-control | 1 | 100m | 512 MB | Serves UI and SSE |
| load-simulator | 1 | 100m | 512 MB | CPU **limit** 500m so it cannot starve the system |
| OpenTelemetry Collector | 1 | 50m | 128 MB | |
| Prometheus | 1 | 100m | 512 MB | 24 h retention, 5 s scrape |
| Tempo | 1 | 50m | 256 MB | 24 h retention |
| Grafana | 1 | 50m | 192 MB | |
| **Total** | | **~1,820m** | **~8.2 GB** | **~3.8 GB headroom** for page cache and spikes |

JVM settings for every service: `-XX:MaxRAMPercentage=70 -XX:+ExitOnOutOfMemoryError`, virtual threads on, Hikari pool 20 (orders, payment) or none. We set CPU **requests** but no CPU **limits** on the Java services (limits cause CFS throttling and latency spikes); the simulator is the exception. If memory gets tight, the first things to trim are Tempo (traces sampled at 10%) and Prometheus retention; the dashboard does not depend on either.

### 15.3 Containers

- One `Dockerfile` per service, multi-stage: build with the Maven wrapper on `eclipse-temurin:25-jdk`, extract Spring Boot's layered jar (`java -Djarmode=tools -jar app.jar extract --layers`), run on `eclipse-temurin:25-jre` as a non-root user with a read-only root filesystem.
- Images are multi-arch (`linux/arm64` required, `linux/amd64` for laptops) and pushed to GitHub Container Registry as `ghcr.io/akbyk/flash-sale-<service>:<git-sha>` plus `:main`.
- Application Class Data Sharing (Spring Boot's CDS support) is a Phase 6 optimisation to cut startup time.

### 15.4 Kubernetes with k3s and Helm

- **k3s** single node, installed by cloud-init on first boot. It bundles Traefik, CoreDNS, a local-path storage class and NetworkPolicy support, which is everything we need.
- **One Helm umbrella chart** at `deploy/helm/flash-sale/`:
  - a library template (`templates/_service.tpl`) that renders a Deployment, Service, ConfigMap, probes, resources and ServiceMonitor-style scrape annotations for each Spring Boot service from a few values;
  - plain StatefulSets for PostgreSQL, Redis and Redpanda using the official images (no third-party charts, so every line is ours and explainable; PVCs on `local-path`);
  - a `Job` that creates topics (`rpk topic create …`) and a Postgres init script that creates one schema and one user per service;
  - `values.yaml` (defaults), `values-local.yaml` (k3d on a laptop), `values-oci.yaml` (the free VM).
- **Probes.** Liveness: `/actuator/health/liveness`. Readiness: `/actuator/health/readiness`, which includes Redis for waiting-room and inventory and Postgres for orders and payment. Startup probe allows 60 s for JVM start.
- **Ingress.** Traefik `IngressRoute` for the public host, TLS from Let's Encrypt through Traefik's built-in ACME resolver (no cert-manager, saves memory). Grafana served at `/grafana` with anonymous viewer access.
- **Rollouts.** `helm upgrade --install --atomic --timeout 5m`, so a failed rollout rolls back automatically. Rolling update with `maxUnavailable: 0, maxSurge: 1` where memory allows; stateful parts use `Recreate`.

### 15.5 Infrastructure as code with Terraform

`deploy/terraform/oci/` creates, with the official `oracle/oci` provider:

- a VCN, a public subnet, an internet gateway and a route table;
- a security list allowing **443 and 80** from anywhere and **22** from the operator's IP only (a variable);
- one `VM.Standard.A1.Flex` instance (2 OCPU, 12 GB, Ubuntu 24.04 aarch64, 100 GB boot volume) with a `cloud-init` file that hardens SSH (keys only), enables unattended upgrades and installs k3s;
- outputs: public IP and the SSH command.

State is kept **outside git** (local file backed up by hand, or an OCI Object Storage bucket as an S3-compatible backend if it fits the free allowance). `terraform fmt -check` and `terraform validate` run in CI; `apply` is run by hand.

### 15.6 CI/CD with GitHub Actions

| Workflow | Trigger | Steps |
|---|---|---|
| `ci.yml` | Pull request, push to `main` | Temurin 25, Maven cache, `./mvnw -B verify` (unit, Lua, integration with Testcontainers, concurrency, ArchUnit, Spotless check), upload test and JaCoCo reports. From Phase 5 also `helm lint`, `terraform fmt -check && terraform validate` |
| `images.yml` | Push to `main` | Build and push multi-arch images with Docker Buildx (native arm64 runners if available for the repo, otherwise QEMU), tag with the commit SHA |
| `deploy.yml` | After `images.yml` succeeds | Connect to the VM (SSH with a deploy key, or Tailscale), run `helm upgrade --install --atomic` with `values-oci.yaml` and the new tag, then a smoke test: health of all services and one scripted buyer journey |
| `nightly.yml` | Schedule (03:00 TRT) | Concurrency tests repeated 20×, a small k6 run against the live demo (protected run, 500 buyers), fail if oversold > 0 |
| `uptime.yml` | Every 30 min | `curl` the public health endpoint, open an issue if it fails twice |

Branch protection on `main`: pull request required, `ci.yml` must pass, linear history.

### 15.7 Secrets

| Secret | Used by | Stored in |
|---|---|---|
| Postgres password per service | orders, payment, sale-control | SOPS-encrypted `deploy/secrets/values-oci.enc.yaml` (age key in a GitHub Actions secret) |
| Buyer cookie HMAC key | gateway | same |
| Admission token HMAC key (at least 32 bytes; a service without its key does not start) | waiting-room, inventory | same |
| Simulator key | gateway, load-simulator | same |
| Load-test key | gateway, k6 | same; for k6, an environment variable |
| Admin password (bcrypt hash) | sale-control | same |
| Grafana admin password | Grafana | same |
| OCI API key, SSH deploy key | Terraform (local), `deploy.yml` | Local machine; GitHub Actions secrets |

Nothing secret is ever committed in plain text, printed in logs, or put in a ConfigMap. Local development uses obviously fake values in `deploy/docker-compose.yml` and `application-local.yml`.

### 15.8 From one node to many (not built, but designed for)

| Concern | Today | At scale |
|---|---|---|
| Stateless services | 1 replica each | N replicas behind Services; leader locks already handle admission and sweeper; HPA or KEDA scaling on queue length |
| Redis | 1 instance | Redis Sentinel for failover, or Cluster (keys already use `{saleId}` hash tags) |
| Postgres | 1 instance | Primary + replica with CloudNativePG; capacity counter sharded if hot (§9.3) |
| Redpanda | 1 broker, RF 1 | 3 brokers, RF 3, `acks=all`, `min.insync.replicas=2` |
| Ingress | Traefik on the VM | Cloud load balancer, CDN for static assets |
| Many sales at once | 1 run at a time | All keys and tables are already keyed by `saleId` |

---

## 16. Security

The demo has no real money or personal data, but it is a public endpoint and an interview topic.

- **Identity.** Buyers are anonymous random UUIDv7 ids in an HMAC-signed, `HttpOnly`, `Secure`, `SameSite=Lax` cookie. No names, emails or passwords are collected. IP addresses are stored only as salted hashes for run limits.
- **Admin.** Admin endpoints (`/admin/v1/**`) are protected by Spring Security with one admin user whose bcrypt hash comes from a secret; HTTP Basic over TLS only.
- **Internal endpoints.** `/internal/v1/**` routes are not in the gateway's routing table, and Kubernetes NetworkPolicies allow only the expected callers (for example, only orders may call inventory's checkout endpoint).
- **Least privilege in Postgres.** One user per service with rights on its own schema only. No superuser in application config.
- **Input validation.** Bean Validation on every request DTO; body size limit at the gateway (P1-9); UUIDs parsed strictly.
- **CSRF.** The UI is same-origin; state-changing calls are `POST` via HTMX with a custom header, and the gateway rejects cross-site `POST`s without it (P3-4, together with the page that sends the header). Until then, `SameSite=Lax` keeps the buyer cookie out of cross-site `POST`s.
- **Containers.** Non-root, read-only root filesystem, no privilege escalation, minimal JRE base image.
- **Supply chain.** Dependabot for Maven, Docker and Actions; the Maven Enforcer plugin bans duplicate and snapshot dependencies; images scanned with Trivy in `images.yml` (report only at first).
- **Network.** Only 80 and 443 open publicly; SSH restricted to one IP, keys only.
- **Secrets.** §15.7.

---

## 17. Roadmap

Each line is one pull request. Each phase ends with something you can demo. Follow the phases in order; inside a phase, the order is a suggestion.

### Phase 0: Foundations

Goal: an empty but professional repo where every later PR has a home, a style and a green CI.

| PR | Milestone |
|---|---|
| P0-1 | Maven parent POM with Spring Boot 4.2 and Spring Cloud 2026.0 BOMs, Maven Wrapper, module list, `.editorconfig`, `.gitignore`, README stub, `CLAUDE.md`, `docs/design.md`, ADR template and ADR-001 to ADR-013 as files |
| P0-2 | Code quality: Spotless (palantir-java-format), Maven Enforcer (Java 25, dependency convergence, no snapshots), JaCoCo reports |
| P0-3 | `platform/web` (problem details handler, request id filter, MDC), `platform/test-support` (Testcontainers `@ServiceConnection` configs), `platform/events` (envelope only) |
| P0-4 | `deploy/docker-compose.yml` with Redis, PostgreSQL (init script: schemas and users) and Redpanda; `scripts/dev-up.sh` |
| P0-5 | GitHub Actions `ci.yml` running `./mvnw -B verify`; branch protection |
| P0-6 | Eight empty Spring Boot apps with actuator, virtual threads on, base ArchUnit rules and one smoke test each |

### Phase 1: The core sale path (synchronous)

Goal: a buyer can queue, reserve and buy, and 2,000 concurrent buyers never oversell. No events yet.

| PR | Milestone |
|---|---|
| P1-1 | `platform/security`: HMAC token and cookie signer and verifier, with tests (expiry, tampering, skew) |
| P1-2 | inventory: `arm` endpoint and `reserve.lua` with a test for every branch |
| P1-3 | inventory: reservation API with token check, jti burn, idempotency and problem details; concurrency tests 1–3 (§14.2) |
| P1-4 | inventory: `checkout.lua`, `release.lua`, `commit.lua`, `sweep.lua`, sweeper with leader lock; `GET …/stock`; concurrency test 5 |
| P1-5 | orders: Flyway schema, `sale_capacity` backstop, checkout with idempotency, synchronous commit to inventory; concurrency test 4 |
| P1-6 | waiting-room: join, position, leave (`join.lua`) |
| P1-7 | waiting-room, in two PRs: (a) admission loop with leader lock, token issuing, stock check in inventory; (b) SSE stream |
| P1-8 | gateway: routes, buyer cookie, stripping of internal headers |
| P1-9 | gateway: Bucket4j rate limits backed by Redis; limit on the body size |
| P1-10 | sale-control: sales table, start, end and reset through synchronous calls (including the reset endpoints of inventory and orders, and `GET …/stats` of orders); global run lock and cooldown |
| P1-11 | End-to-end test on docker compose: one buyer through the full path, then 500 scripted buyers for 50 units with oversold = 0 |
| P1-12 | Walking skeleton online: run the compose stack on the Oracle VM by hand (runbook in `docs/runbooks/`), so a live link exists early. Needs basic HTTPS, because browsers do not keep the `Secure` buyer cookie over plain HTTP |

### Phase 2: Events and the saga

Goal: payment happens asynchronously, failures compensate, and duplicates change nothing.

| PR | Milestone |
|---|---|
| P2-1 | Event types and JSON Schemas in `platform/events`, contract tests; topic creation script; Redpanda in Testcontainers |
| P2-2 | `platform/outbox`: outbox writer, single active relay (advisory lock), inbox helper, cleanup job; crash-after-send test |
| P2-3 | orders: `OrderPlaced` via outbox; remove synchronous commit |
| P2-4 | fake-psp with runtime-configurable latency, declines, errors and hangs |
| P2-5 | payment: consumer, `payments` table, PSP client with Resilience4j, scheduled retries, result events via outbox |
| P2-6 | orders: consume payment results; confirm, or cancel and release capacity |
| P2-7 | inventory: consume `OrderConfirmed`/`OrderCancelled`; publish `HoldExpired` and `StockLevelChanged` (on change and every second) |
| P2-8 | Sale lifecycle through `sales.events.v1` (replaces Phase 1 synchronous calls); waiting-room driven by `StockLevelChanged` |
| P2-9 | Error handling: retries with backoff, dead-letter topics, DLT metric |
| P2-10 | Concurrency tests 6–7 and an end-to-end saga test with a 30% decline rate |

### Phase 3: The demo experience

Goal: a stranger can open the page, start a sale, join it, and break it on purpose.

| PR | Milestone |
|---|---|
| P3-1 | load-simulator: buyer script on virtual threads, caps, internal API |
| P3-2 | gateway: simulator identity path with the internal key and its own bucket; load-test key, off by default |
| P3-3 | sale-control: runs, stats aggregation, SSE stats stream, reconciler |
| P3-4 | Web UI: landing page, control panel, live dashboard (HTMX, SSE, chart); gateway: routes to the pages, and rejection of cross-site `POST`s |
| P3-5 | Join the crowd: queue stream, buy button, countdown, order status |
| P3-6 | Unprotected run: `naive` package, `sandbox` schema, ArchUnit isolation rule, side-by-side report |
| P3-7 | Auto reset, cooldown, per-IP run limit, last-run report card |

### Phase 4: Observability and hardening

Goal: you can see inside every request and prove the failure modes in §10.

| PR | Milestone |
|---|---|
| P4-1 | Custom metrics from §13.2 in every service |
| P4-2 | OpenTelemetry tracing, including propagation through Kafka headers and the envelope |
| P4-3 | OTel Collector, Prometheus, Tempo, Grafana in compose; provisioned dashboards |
| P4-4 | Prometheus alert rules (§13.4) |
| P4-5 | Bulkheads and Resilience4j settings from §10; latency and outage tests with Toxiproxy via Testcontainers |
| P4-6 | Redis stock rebuild and the "recovering" state |

### Phase 5: Kubernetes and the cloud

Goal: one merge to `main` updates the public demo.

| PR | Milestone |
|---|---|
| P5-1 | Dockerfiles (multi-stage, layered, non-root) and `images.yml` pushing arm64 images to GHCR |
| P5-2 | Terraform for OCI: network, security list, A1 instance, cloud-init with k3s |
| P5-3 | Helm umbrella chart: service library template, StatefulSets, topic job, probes, resources from §15.2, SOPS secrets |
| P5-4 | NetworkPolicies; Traefik ingress with Let's Encrypt; domain |
| P5-5 | `deploy.yml` with `--atomic` rollouts and a post-deploy smoke test |
| P5-6 | Observability stack on k3s; public read-only Grafana |
| P5-7 | `uptime.yml` and runbooks (redeploy, restore after VM loss, rotate secrets) |

### Phase 6: Polish and proof

Goal: the README convinces a recruiter in 60 seconds and an engineer in 10 minutes.

| PR | Milestone |
|---|---|
| P6-1 | k6 scripts and first real results; replace the targets in §3.2 with measured numbers |
| P6-2 | Chaos runs (kill Redis, Redpanda and payment mid-run) with results in `docs/results/` |
| P6-3 | README: pitch, GIF, video link, architecture picture, results table, "run it locally in three commands", ADR links |
| P6-4 | Demo video |
| P6-5 | Final pass on ADRs and this document; add "Lessons learned" |

**If time is short:** Phases 0, 1 and 3 (with P3-6) already make a strong demo. Phase 2 is what makes it "enterprise"; Phase 5 is what makes it "live". Do not start Phase 5 before Phase 2 is green.

---

## 18. Architecture Decision Records

Full ADRs live in `docs/adr/NNNN-title.md` using this template: **Status, Context, Decision, Consequences, Alternatives considered**. Summaries:

### ADR-001: Microservices in one Maven multi-module repository

- **Context.** The goal is to show service boundaries, events and deployment, built by one person.
- **Decision.** Eight services and shared `platform/*` libraries in one repo, one parent POM, one CI pipeline.
- **Consequences.** Atomic changes across services and one build command; the risk of hidden coupling is handled by ArchUnit rules and by never sharing domain classes, only `platform/*` utilities and event contracts.
- **Alternatives.** A modular monolith (simpler, and honestly the right first choice for many real products, worth saying in interviews; rejected because the project's purpose is to show distributed patterns). One repo per service (overhead with no benefit for one developer).

### ADR-002: Java 25, Spring Boot 4.2, Spring MVC on virtual threads

- **Context.** Thousands of concurrent, mostly waiting requests on two cores.
- **Decision.** Java 25 LTS, Spring Boot 4.2, Spring MVC with `spring.threads.virtual.enabled=true`. No WebFlux.
- **Consequences.** Plain blocking code that is easy to read and debug, with concurrency close to reactive for I/O-bound work. Pools (Hikari, Lettuce, HTTP clients) become the limit, so bulkheads are required (§9.6). Java 25 removes pinning in `synchronized` blocks.
- **Alternatives.** WebFlux (powerful but harder to read, test and explain; reactive drivers everywhere). Java 21 (works, but 25 is the current LTS and fixes pinning).

### ADR-003: Redis Lua as the stock gate, Postgres as the backstop

- **Context.** Stock must never oversell under thousands of concurrent requests, and the check must be fast.
- **Decision.** Atomic Lua scripts in Redis decide holds; a conditional update plus a check constraint in Postgres has the final word at checkout.
- **Consequences.** Sub-millisecond gate, durable truth, two layers to explain. Redis drift is possible but harmless and measured (§9.5).
- **Alternatives.** Postgres only with `SELECT … FOR UPDATE` (correct, but every attempt hits the database and the hot row; fine for low traffic, collapses under the spike). Optimistic locking with version columns (retry storms under contention). Redis only (fast, but durability gaps could oversell).

### ADR-004: Explicit expiry index and sweeper instead of Redis key expiry

- **Context.** Holds must return stock when they expire.
- **Decision.** A sorted set scored by expiry time, swept every 500 ms by a leader-elected job running a Lua script.
- **Consequences.** Deterministic, testable expiry with a controllable clock; at most 500 ms late.
- **Alternatives.** Key TTL with keyspace notifications (notifications are fire-and-forget; a missed one would leak a unit forever).

### ADR-005: Transactional outbox with a polling relay (superseded by ADR-014)

- **Context.** State changes and their events must not be lost or diverge.
- **Decision.** Each producing service writes events to an `outbox` table in the same transaction; a relay polls with `FOR UPDATE SKIP LOCKED` and publishes.
- **Consequences.** No dual-write bug; at-least-once delivery handled by inboxes; up to about 100 ms extra latency.
- **Alternatives.** Debezium CDC (elegant, but another heavy component and Kafka Connect on a small VM). Kafka transactions (cannot include the Postgres write).

### ADR-006: Redpanda instead of Apache Kafka

- **Context.** We want Kafka's API and semantics on a 12 GB machine.
- **Decision.** A single Redpanda broker.
- **Consequences.** Same client libraries (Spring for Apache Kafka) and concepts; one container; tuned to about 1.5 GB. Interview point: the code would run unchanged against Kafka.
- **Alternatives.** Kafka with KRaft (heavier JVM). RabbitMQ (fine for task queues, but we want partitioned, replayable logs). Redis Streams (lighter, but mixes concerns with the stock store).

### ADR-007: Choreographed saga

- **Context.** Payment can fail after the order exists; the unit must return.
- **Decision.** Services react to each other's events; compensation is a chain of idempotent local transactions.
- **Consequences.** Loose coupling and no central coordinator; the flow is spread across services, so the sequence diagrams in §7 and tracing are the map.
- **Alternatives.** An orchestrator service or a workflow engine such as Temporal (better past about five steps or with complex branching; overkill here).

### ADR-008: Server-Sent Events for live updates

- **Context.** Browsers need queue positions and dashboard numbers pushed to them.
- **Decision.** SSE.
- **Consequences.** One-way push over plain HTTP, automatic reconnect in browsers, works through Traefik with no special setup, supported by HTMX. One connection per viewer is cheap with virtual threads.
- **Alternatives.** WebSockets (two-way, which we do not need, and more moving parts). Polling (simple, used by simulated buyers to save connections).

### ADR-009: One Postgres instance, a schema and user per service

- **Context.** Database-per-service ownership, on a machine that cannot run four databases.
- **Decision.** One instance; each service gets its own schema and its own user with rights only there.
- **Consequences.** Ownership enforced by permissions; cheap; one instance to back up. A noisy service can still affect others (acceptable here).
- **Alternatives.** Separate instances (memory). One shared schema (no ownership).

### ADR-010: k3s on one Oracle Always Free Ampere VM, Helm, no GitOps operator

- **Context.** We want real Kubernetes, free.
- **Decision.** k3s single node, our own Helm chart, deploys pushed from GitHub Actions.
- **Consequences.** Real Kubernetes objects (Deployments, StatefulSets, probes, NetworkPolicies, Ingress) at zero cost; no high availability.
- **Alternatives.** Managed Kubernetes (OKE control plane, or other clouds) costs money or has tighter free limits. Argo CD (good practice, but about 500 MB of memory). Docker Compose only (simpler, but does not show Kubernetes skills; used in Phase 1 as a stepping stone).

### ADR-011: The unprotected demo is a separate sandbox, not a flag on the real path

- **Context.** The demo must show overselling, but the real path must never be able to oversell.
- **Decision.** A separate `naive` package in sale-control with its own `sandbox` schema; no switch exists in the protected services.
- **Consequences.** The guarantee cannot be turned off by configuration or by mistake; ArchUnit enforces isolation. Slight duplication of UI wiring.
- **Alternatives.** A feature flag that skips the Lua script and constraints (would mean shipping code that can oversell in the real path).

### ADR-012: Maven over Gradle

- **Context.** Build tool for a multi-module Spring project that recruiters and teams will read.
- **Decision.** Maven with the Maven Wrapper.
- **Consequences.** Declarative, widely used in enterprise Java teams, simple for reviewers. Slower than Gradle with its build cache, which does not matter at this size.
- **Alternatives.** Gradle with Kotlin DSL and convention plugins (faster and more flexible, more to explain).

### ADR-013: Spring Data JDBC and `JdbcClient`, no JPA

- **Context.** The hot paths depend on exact SQL: conditional updates, `SKIP LOCKED`, partial unique indexes.
- **Decision.** Spring Data JDBC for simple aggregates, `JdbcClient` for the hot paths, Flyway for schema.
- **Consequences.** What runs is what you wrote; no lazy loading, no dirty checking surprises, easy to explain under questioning.
- **Alternatives.** JPA/Hibernate (familiar and productive for CRUD; hides the SQL that this project is about). jOOQ (excellent, but code generation adds setup).

### ADR-014: Single active outbox relay, and state messages where there is no database

- **Context.** ADR-005 has two gaps. Several relays using `SKIP LOCKED` can publish the events of one order out of order. And inventory has no Postgres, so it cannot write an outbox row together with a Redis change.
- **Decision.** Services with Postgres keep the transactional outbox, but only one relay per service publishes at a time, guarded by a PostgreSQL advisory lock taken inside the relay transaction. Inventory has no outbox: it publishes its current stock state on change and at least once a second while a sale is live.
- **Consequences.** Events of one order stay in order, and a crashed relay releases the lock by itself. Orders and payment do not need Redis just for leader election. One relay limits throughput, which is far above what one VM needs. A lost stock message is corrected within about a second, which is acceptable because it only guides admission; the Lua gate and the Postgres backstop decide what is sold.
- **Alternatives.** `SKIP LOCKED` with one relay per key range (keeps parallelism, more to explain). A Redis lease (adds Redis to services that do not use it, and a lease can expire while its holder still works). A Redis Stream as outbox for inventory (no skipped events, but another relay). Postgres for inventory (Redis and Postgres cannot commit together, so the gap would remain).

### ADR-015: Sold out is final only when every unit is committed

- **Context.** Stock can reach zero while some units are only on hold or waiting for payment. Expired holds and failed payments put those units back on sale.
- **Decision.** At zero stock, admission pauses and buyers keep their place in line. The sale is sold out only when every unit belongs to a confirmed order. Until then, a reservation attempt answers `ALL_UNITS_HELD`, and it does not use up the admission token.
- **Consequences.** Returned units are sold, and visitors can see compensation working live. There are two "no stock" answers to explain. Buyers may wait in line for a unit that never comes, up to the 3 minute run limit.
- **Alternatives.** Final at the first zero (simpler, but every declined payment leaves a unit unsold).

---

## 19. Open questions

| # | Question | Default until decided |
|---|---|---|
| Q1 | Which domain? A free DuckDNS subdomain, `sslip.io`, or a cheap custom domain? | DuckDNS subdomain |
| Q2 | How does `deploy.yml` reach the VM safely: SSH with a deploy key, or Tailscale? | SSH with a key, port 22 limited to known IPs where possible |
| Q3 | Hold duration: is 60 s right for the demo, or should it be 30 s so the sweeper is visible? | 60 s, configurable |
| Q4 | Should the dashboard also show a small Grafana embed, or stay independent? | Independent, link to Grafana |
| Q5 | Keep Tempo, or cut traces to save memory if the budget is tight? | Keep, 10% sampling under load |
| Q6 | When (if ever) to shard `sale_capacity` (§9.3)? | Only if k6 shows checkout lock waits above 20 ms p99 |
| Q7 | Add proof-of-work on queue join (§11.3)? | Stretch goal after Phase 6 |
| Q8 | Two replicas of inventory and waiting-room on the VM to demonstrate leader election? | Try in Phase 5 if memory headroom stays above 3 GB |
| Q9 | GraalVM native images to cut memory? | No; startup is not the bottleneck and native builds complicate CI |
| Q10 | How does waiting-room count `admittedButUnused` (§6.2)? | Decided in P1-7: it asks inventory which of the buyers it let in have a unit (§6.2) |

---

## 20. Interview talking points

Questions you should expect, and where the answer lives.

| Question | Short answer | Section |
|---|---|---|
| How do you guarantee no oversell? | Atomic Lua gate in Redis, plus a conditional update and check constraint in Postgres as the authoritative backstop. | §9.2, §9.3 |
| What if Redis loses data? | Redis can only become too generous; the backstop refuses extra orders; stock is rebuilt from Postgres. | §9.5, FM2 |
| Why not just `SELECT … FOR UPDATE`? | Correct but every attempt hits the hot row; the queue and Redis keep the database out of the spike. | ADR-003 |
| How do you avoid losing events? | Transactional outbox; at-least-once relay; idempotent consumers. Inventory re-sends its state instead. | §7.4, §9.4 |
| What happens when payment fails? | Choreographed saga: order cancelled, capacity freed, hold released, stock back on sale. | §7.6 |
| How do you handle duplicates? | Idempotency keys for clients, inbox for events, conditional state transitions. | §9.4 |
| Why virtual threads, and what is the catch? | Cheap blocking concurrency; the catch is that pools become the bottleneck, so bulkheads are needed. | §9.6 |
| How is it fair? | Strict sequence-number queue, idempotent join, signed tokens good for one hold, one hold per buyer. | §7.2, §11.2 |
| How do you protect against bots? | Rate limits per IP and buyer in Redis-backed buckets; the queue makes refresh and multi-tab useless. | §11 |
| Why Redpanda and not Kafka? | Same API, a fraction of the memory on a 12 GB box. | ADR-006 |
| Why microservices for this? | To show the patterns; a modular monolith would be a fine real-world first step. | ADR-001 |
| How would you scale it out? | Replicas with leader locks, Redis Cluster with hash tags, Redpanda RF 3, Postgres replicas. | §15.8 |
| How do you know it works? | Concurrency tests in CI, a reconciler counting from rows, k6 results, chaos runs. | §14 |

