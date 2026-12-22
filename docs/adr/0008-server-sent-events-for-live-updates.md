# ADR-008: Server-Sent Events for live updates

## Status

Accepted, 2026-12-22

## Context

Browsers need queue positions and dashboard numbers pushed to them.

## Decision

SSE.

## Consequences

One-way push over plain HTTP, automatic reconnect in browsers, works through Traefik with no special setup, supported by HTMX. One connection per viewer is cheap with virtual threads.

## Alternatives considered

WebSockets (two-way, which we do not need, and more moving parts). Polling (simple, used by simulated buyers to save connections).
