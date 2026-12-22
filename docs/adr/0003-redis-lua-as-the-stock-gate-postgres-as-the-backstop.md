# ADR-003: Redis Lua as the stock gate, Postgres as the backstop

## Status

Accepted, 2026-12-22

## Context

Stock must never oversell under thousands of concurrent requests, and the check must be fast.

## Decision

Atomic Lua scripts in Redis decide holds; a conditional update plus a check constraint in Postgres has the final word at checkout.

## Consequences

Sub-millisecond gate, durable truth, two layers to explain. Redis drift is possible but harmless and measured (§9.5).

## Alternatives considered

Postgres only with `SELECT … FOR UPDATE` (correct, but every attempt hits the database and the hot row; fine for low traffic, collapses under the spike). Optimistic locking with version columns (retry storms under contention). Redis only (fast, but durability gaps could oversell).
