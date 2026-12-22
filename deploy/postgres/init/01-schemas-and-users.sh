#!/bin/sh
# One schema and one user per service (ADR-009). A user has rights on its own schemas only, so the
# database itself enforces data ownership. Tables come later, from each service's Flyway migrations.
set -eu

: "${ORDERS_DB_PASSWORD:?}" "${PAYMENT_DB_PASSWORD:?}" "${SALE_CONTROL_DB_PASSWORD:?}"

# :'name' and :"name" let psql quote the values, so a special character in a password is safe.
psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" \
    -v db="$POSTGRES_DB" \
    -v orders_password="$ORDERS_DB_PASSWORD" \
    -v payment_password="$PAYMENT_DB_PASSWORD" \
    -v sale_control_password="$SALE_CONTROL_DB_PASSWORD" <<'SQL'

-- By default every user may connect and create temporary tables. Allow only the users below.
revoke all on database :"db" from public;
revoke all on schema public from public;

create role orders login password :'orders_password';
create role payment login password :'payment_password';
create role sale_control login password :'sale_control_password';
grant connect on database :"db" to orders, payment, sale_control;

-- The owner of a schema can do everything in it. Nobody else gets any rights.
create schema orders authorization orders;
create schema payment authorization payment;
create schema sale_control authorization sale_control;

-- Only for the unprotected demo run (ADR-011). Owned by sale-control, separate from its real tables.
create schema sandbox authorization sale_control;

-- Lets each service write "outbox" instead of "orders.outbox". The sandbox is left out on purpose:
-- code must name it, so nothing uses it by accident.
alter role orders set search_path = orders;
alter role payment set search_path = payment;
alter role sale_control set search_path = sale_control;
SQL
