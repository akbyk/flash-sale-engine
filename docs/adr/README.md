# Architecture Decision Records

Each file records one decision and its reasons. References like §9.5 point to [the design document](../design.md).

To add one, copy [the template](0000-template.md) and use the next number. The decision in an accepted ADR is never edited: write a new ADR that supersedes it, then update the old one's status.

| ADR | Decision | Status |
|---|---|---|
| [001](0001-microservices-in-one-maven-multi-module-repository.md) | Microservices in one Maven multi-module repository | Accepted |
| [002](0002-java-25-spring-boot-4-2-spring-mvc-on-virtual-threads.md) | Java 25, Spring Boot 4.2, Spring MVC on virtual threads | Accepted |
| [003](0003-redis-lua-as-the-stock-gate-postgres-as-the-backstop.md) | Redis Lua as the stock gate, Postgres as the backstop | Accepted |
| [004](0004-explicit-expiry-index-and-sweeper-instead-of-redis-key-expiry.md) | Explicit expiry index and sweeper instead of Redis key expiry | Accepted |
| [005](0005-transactional-outbox-with-a-polling-relay.md) | Transactional outbox with a polling relay | Superseded by 014 |
| [006](0006-redpanda-instead-of-apache-kafka.md) | Redpanda instead of Apache Kafka | Accepted |
| [007](0007-choreographed-saga.md) | Choreographed saga | Accepted |
| [008](0008-server-sent-events-for-live-updates.md) | Server-Sent Events for live updates | Accepted |
| [009](0009-one-postgres-instance-a-schema-and-user-per-service.md) | One Postgres instance, a schema and user per service | Accepted |
| [010](0010-k3s-on-one-oracle-always-free-ampere-vm-helm-no-gitops-operator.md) | k3s on one Oracle Always Free Ampere VM, Helm, no GitOps operator | Accepted |
| [011](0011-the-unprotected-demo-is-a-separate-sandbox-not-a-flag-on-the-real-path.md) | The unprotected demo is a separate sandbox, not a flag on the real path | Accepted |
| [012](0012-maven-over-gradle.md) | Maven over Gradle | Accepted |
| [013](0013-spring-data-jdbc-and-jdbcclient-no-jpa.md) | Spring Data JDBC and `JdbcClient`, no JPA | Accepted |
| [014](0014-single-active-outbox-relay-and-state-messages.md) | Single active outbox relay, and state messages where there is no database | Accepted |
| [015](0015-sold-out-is-final-only-when-every-unit-is-committed.md) | Sold out is final only when every unit is committed | Accepted |
