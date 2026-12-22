# ADR-015: Sold out is final only when every unit is committed

## Status

Accepted, 2026-12-22

## Context

Stock can reach zero while some units are only on hold or waiting for payment. Expired holds and failed payments put those units back on sale.

## Decision

At zero stock, admission pauses and buyers keep their place in line. The sale is sold out only when every unit belongs to a confirmed order. Until then, a reservation attempt answers `ALL_UNITS_HELD`, and it does not use up the admission token.

## Consequences

Returned units are sold, and visitors can see compensation working live. There are two "no stock" answers to explain. Buyers may wait in line for a unit that never comes, up to the 3 minute run limit.

## Alternatives considered

Final at the first zero (simpler, but every declined payment leaves a unit unsold).
