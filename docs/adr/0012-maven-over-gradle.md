# ADR-012: Maven over Gradle

## Status

Accepted, 2026-12-22

## Context

Build tool for a multi-module Spring project that recruiters and teams will read.

## Decision

Maven with the Maven Wrapper.

## Consequences

Declarative, widely used in enterprise Java teams, simple for reviewers. Slower than Gradle with its build cache, which does not matter at this size.

## Alternatives considered

Gradle with Kotlin DSL and convention plugins (faster and more flexible, more to explain).
