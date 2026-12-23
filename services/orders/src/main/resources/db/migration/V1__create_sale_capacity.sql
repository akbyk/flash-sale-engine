-- The backstop: what Postgres knows about the stock of a sale. Redis decides quickly, this table decides finally.
create table sale_capacity (
    sale_id      uuid primary key,
    total_stock  int not null check (total_stock > 0),
    committed    int not null default 0,
    price_minor  bigint not null check (price_minor >= 0),
    currency     char(3) not null,
    created_at   timestamptz not null default now(),
    -- The last line of defence. Even a buggy statement cannot sell more than the stock.
    constraint committed_within_stock check (committed between 0 and total_stock)
);
