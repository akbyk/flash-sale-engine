# ADR-009: One Postgres instance, a schema and user per service

## Status

Accepted, 2026-12-22

## Context

Database-per-service ownership, on a machine that cannot run four databases.

## Decision

One instance; each service gets its own schema and its own user with rights only there.

## Consequences

Ownership enforced by permissions; cheap; one instance to back up. A noisy service can still affect others (acceptable here).

## Alternatives considered

Separate instances (memory). One shared schema (no ownership).
