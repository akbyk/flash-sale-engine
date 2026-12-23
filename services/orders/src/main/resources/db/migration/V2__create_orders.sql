create table orders (
    id              uuid primary key,
    sale_id         uuid not null references sale_capacity (sale_id),
    buyer_id        uuid not null,
    reservation_id  uuid not null,
    status          text not null check (status in ('PENDING_PAYMENT', 'CONFIRMED', 'CANCELLED')),
    amount_minor    bigint not null check (amount_minor >= 0),
    currency        char(3) not null,
    failure_reason  text,
    created_at      timestamptz not null default now(),
    updated_at      timestamptz not null default now(),
    version         int not null default 0,
    constraint uq_orders_reservation unique (reservation_id)
);

-- One active order per buyer and sale. A cancelled order does not block a new attempt.
create unique index uq_orders_active_buyer
    on orders (sale_id, buyer_id)
    where status in ('PENDING_PAYMENT', 'CONFIRMED');

create index ix_orders_sale_status on orders (sale_id, status);

-- The first answer to a request, for when the buyer repeats it. The buyer is part of the key, because two
-- buyers may pick the same text.
create table idempotency_keys (
    buyer_id         uuid not null,
    key              text not null,
    request_hash     text not null,
    response_status  int not null,
    response_body    jsonb not null,
    created_at       timestamptz not null default now(),
    primary key (buyer_id, key)
);
