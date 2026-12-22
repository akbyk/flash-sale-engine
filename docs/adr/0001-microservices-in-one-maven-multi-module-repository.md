# ADR-001: Microservices in one Maven multi-module repository

## Status

Accepted, 2026-12-22

## Context

The goal is to show service boundaries, events and deployment, built by one person.

## Decision

Eight services and shared `platform/*` libraries in one repo, one parent POM, one CI pipeline.

## Consequences

Atomic changes across services and one build command; the risk of hidden coupling is handled by ArchUnit rules and by never sharing domain classes, only `platform/*` utilities and event contracts.

## Alternatives considered

A modular monolith (simpler, and honestly the right first choice for many real products, worth saying in interviews; rejected because the project's purpose is to show distributed patterns). One repo per service (overhead with no benefit for one developer).
