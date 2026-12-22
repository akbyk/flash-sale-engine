# ADR-004: Explicit expiry index and sweeper instead of Redis key expiry

## Status

Accepted, 2026-12-22

## Context

Holds must return stock when they expire.

## Decision

A sorted set scored by expiry time, swept every 500 ms by a leader-elected job running a Lua script.

## Consequences

Deterministic, testable expiry with a controllable clock; at most 500 ms late.

## Alternatives considered

Key TTL with keyspace notifications (notifications are fire-and-forget; a missed one would leak a unit forever).
