# ADR-006: Redpanda instead of Apache Kafka

## Status

Accepted, 2026-12-22

## Context

We want Kafka's API and semantics on a 12 GB machine.

## Decision

A single Redpanda broker.

## Consequences

Same client libraries (Spring for Apache Kafka) and concepts; one container; tuned to about 1.5 GB. Interview point: the code would run unchanged against Kafka.

## Alternatives considered

Kafka with KRaft (heavier JVM). RabbitMQ (fine for task queues, but we want partitioned, replayable logs). Redis Streams (lighter, but mixes concerns with the stock store).
