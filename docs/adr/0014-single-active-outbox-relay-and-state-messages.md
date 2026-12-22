# ADR-014: Single active outbox relay, and state messages where there is no database

## Status

Accepted, 2026-12-22. Supersedes ADR-005.

## Context

ADR-005 has two gaps. Several relays using `SKIP LOCKED` can publish the events of one order out of order. And inventory has no Postgres, so it cannot write an outbox row together with a Redis change.

## Decision

Services with Postgres keep the transactional outbox, but only one relay per service publishes at a time, guarded by a PostgreSQL advisory lock taken inside the relay transaction. Inventory has no outbox: it publishes its current stock state on change and at least once a second while a sale is live.

## Consequences

Events of one order stay in order, and a crashed relay releases the lock by itself. Orders and payment do not need Redis just for leader election. One relay limits throughput, which is far above what one VM needs. A lost stock message is corrected within about a second, which is acceptable because it only guides admission; the Lua gate and the Postgres backstop decide what is sold.

## Alternatives considered

`SKIP LOCKED` with one relay per key range (keeps parallelism, more to explain). A Redis lease (adds Redis to services that do not use it, and a lease can expire while its holder still works). A Redis Stream as outbox for inventory (no skipped events, but another relay). Postgres for inventory (Redis and Postgres cannot commit together, so the gap would remain).
