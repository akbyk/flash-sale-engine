# ADR-007: Choreographed saga

## Status

Accepted, 2026-12-22

## Context

Payment can fail after the order exists; the unit must return.

## Decision

Services react to each other's events; compensation is a chain of idempotent local transactions.

## Consequences

Loose coupling and no central coordinator; the flow is spread across services, so the sequence diagrams in §7 and tracing are the map.

## Alternatives considered

An orchestrator service or a workflow engine such as Temporal (better past about five steps or with complex branching; overkill here).
