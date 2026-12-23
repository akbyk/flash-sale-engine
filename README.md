# Flash Sale Engine

[![CI](https://github.com/akbyk/flash-sale-engine/actions/workflows/ci.yml/badge.svg)](https://github.com/akbyk/flash-sale-engine/actions/workflows/ci.yml)

Spring Boot microservices for a flash sale: thousands of buyers compete for a few hundred items in the same second, and the design goal is to sell each item exactly once and never oversell.

> **Status: Phase 1 (the core sale path) is in progress.** All eight services start and report their health. Buyers cannot use anything yet.

## How it will work

- A **waiting room** absorbs the spike and admits buyers at a controlled rate.
- **Redis Lua scripts** check and take stock in one atomic step.
- **PostgreSQL constraints** have the final word and refuse any order beyond the stock.
- **Events, a transactional outbox and a saga** finish orders and return stock when payment fails.

## Build

You need JDK 25 and Docker. The Maven Wrapper downloads Maven. Docker must be running, because integration tests start real containers.

```bash
./mvnw -B verify          # build, test, check formatting
./mvnw spotless:apply     # fix formatting
```

On Windows PowerShell, use `.\mvnw.cmd -B verify`.

To run Redis, PostgreSQL and Redpanda locally (in Git Bash on Windows):

```bash
./scripts/dev-up.sh       # start and wait until ready
./scripts/dev-down.sh     # stop and delete the local data
```

To start one service (JDK 25 must be the `java` on your path, and inventory needs the local Redis from above):

```bash
./mvnw -pl services/inventory -am package -DskipTests
java -jar services/inventory/target/inventory-0.1.0-SNAPSHOT.jar --spring.profiles.active=local
curl localhost:8082/actuator/health/readiness
```

## Repository layout

| Path | Content |
|---|---|
| `platform/` | Shared libraries without business logic |
| `services/` | The eight services |
| `deploy/` | Local infrastructure (Docker Compose) |
| `scripts/` | Start and stop the local infrastructure |
| `docs/` | Design document and decision records |

## Documentation

- [System design](docs/design.md), including the [roadmap](docs/design.md#17-roadmap)
- [Architecture Decision Records](docs/adr/README.md)
- [Working in this repository](CLAUDE.md)
