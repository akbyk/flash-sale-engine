# ADR-005: Transactional outbox with a polling relay

## Status

Superseded by [ADR-014](0014-single-active-outbox-relay-and-state-messages.md) (accepted 2026-12-22)

## Context

State changes and their events must not be lost or diverge.

## Decision

Each producing service writes events to an `outbox` table in the same transaction; a relay polls with `FOR UPDATE SKIP LOCKED` and publishes.

## Consequences

No dual-write bug; at-least-once delivery handled by inboxes; up to about 100 ms extra latency.

## Alternatives considered

Debezium CDC (elegant, but another heavy component and Kafka Connect on a small VM). Kafka transactions (cannot include the Postgres write).
