# Flash Sale Engine

Spring Boot microservices for a flash sale: thousands of buyers compete for a few hundred items in the same second, and the design goal is to sell each item exactly once and never oversell.

> **Status: Phase 0 (foundations).** The build and module layout exist. There is no runnable service yet.

## How it will work

- A **waiting room** absorbs the spike and admits buyers at a controlled rate.
- **Redis Lua scripts** check and take stock in one atomic step.
- **PostgreSQL constraints** have the final word and refuse any order beyond the stock.
- **Events, a transactional outbox and a saga** finish orders and return stock when payment fails.

## Build

You need JDK 25 and Docker. The Maven Wrapper downloads Maven. Docker is not used until the first integration tests arrive.

```bash
./mvnw -B verify          # build, test, check formatting
./mvnw spotless:apply     # fix formatting
```

On Windows PowerShell, use `.\mvnw.cmd -B verify`.

## Repository layout

| Path | Content |
|---|---|
| `platform/` | Shared libraries without business logic |
| `services/` | The eight services |
| `docs/` | Design document and decision records |

## Documentation

- [System design](docs/design.md), including the [roadmap](docs/design.md#17-roadmap)
- [Architecture Decision Records](docs/adr/README.md)
- [Working in this repository](CLAUDE.md)
