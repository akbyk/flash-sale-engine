# ADR-002: Java 25, Spring Boot 4.2, Spring MVC on virtual threads

## Status

Accepted, 2026-12-22

## Context

Thousands of concurrent, mostly waiting requests on two cores.

## Decision

Java 25 LTS, Spring Boot 4.2, Spring MVC with `spring.threads.virtual.enabled=true`. No WebFlux.

## Consequences

Plain blocking code that is easy to read and debug, with concurrency close to reactive for I/O-bound work. Pools (Hikari, Lettuce, HTTP clients) become the limit, so bulkheads are required (§9.6). Java 25 removes pinning in `synchronized` blocks.

## Alternatives considered

WebFlux (powerful but harder to read, test and explain; reactive drivers everywhere). Java 21 (works, but 25 is the current LTS and fixes pinning).
