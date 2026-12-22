# ADR-011: The unprotected demo is a separate sandbox, not a flag on the real path

## Status

Accepted, 2026-12-22

## Context

The demo must show overselling, but the real path must never be able to oversell.

## Decision

A separate `naive` package in sale-control with its own `sandbox` schema; no switch exists in the protected services.

## Consequences

The guarantee cannot be turned off by configuration or by mistake; ArchUnit enforces isolation. Slight duplication of UI wiring.

## Alternatives considered

A feature flag that skips the Lua script and constraints (would mean shipping code that can oversell in the real path).
