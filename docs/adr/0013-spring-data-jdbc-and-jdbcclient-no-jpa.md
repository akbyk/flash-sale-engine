# ADR-013: Spring Data JDBC and `JdbcClient`, no JPA

## Status

Accepted, 2026-12-22

## Context

The hot paths depend on exact SQL: conditional updates, `SKIP LOCKED`, partial unique indexes.

## Decision

Spring Data JDBC for simple aggregates, `JdbcClient` for the hot paths, Flyway for schema.

## Consequences

What runs is what you wrote; no lazy loading, no dirty checking surprises, easy to explain under questioning.

## Alternatives considered

JPA/Hibernate (familiar and productive for CRUD; hides the SQL that this project is about). jOOQ (excellent, but code generation adds setup).
