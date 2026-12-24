-- A bank's view of a transaction is not final when it first publishes it. A card hold settles at a
-- different amount, a merchant's name is tidied up, a charge is withdrawn altogether. Until now a
-- transaction was stored once and never looked at again, so the app kept the first thing it was told
-- for ever: a £1.00 fuel hold stayed £1.00, and the balance on the screen stayed wrong.

-- A transaction the bank has withdrawn. Kept, not deleted: the user saw it, and a row that vanishes
-- without a trace is how an app loses their trust. Left out of every total.
alter table transactions
    add column if not exists withdrawn_at timestamp(6) with time zone;
create index if not exists transactions_withdrawn on transactions (bank_account_id, withdrawn_at);

-- Every change the bank has made to a transaction after we stored it, so the user can see that the
-- £1.00 became £62.40 and that the app did not simply get it wrong.
create table if not exists transaction_amendments (
    id             bigserial primary key,
    transaction_id bigint      not null references transactions (id) on delete cascade,
    field          varchar(16) not null check (field in ('AMOUNT', 'DATE', 'NAME', 'PENDING', 'WITHDRAWN')),
    old_value      varchar(200),
    new_value      varchar(200),
    -- For AMOUNT and WITHDRAWN: the change in money, money out positive, so the reconciliation can
    -- add it up without parsing the text above.
    amount_change  numeric(14, 2),
    seen_at        timestamp(6) with time zone not null
);
create index if not exists transaction_amendments_transaction
    on transaction_amendments (transaction_id, seen_at);
create index if not exists transaction_amendments_seen on transaction_amendments (seen_at);

-- One reconciliation of an account: what the bank said the balance was, what our own movement
-- accounts for, and the difference. Kept so the app can show when the figures last added up, and so
-- the next check knows where to start counting from.
create table if not exists balance_checks (
    id                bigserial primary key,
    bank_account_id   bigint         not null references bank_accounts (id) on delete cascade,
    verdict           varchar(24)    not null,
    previous_balance  numeric(14, 2),
    reported_balance  numeric(14, 2) not null,
    expected_balance  numeric(14, 2) not null,
    difference        numeric(14, 2) not null,
    movements_counted integer        not null,
    explanation       varchar(600)   not null,
    checked_at        timestamp(6) with time zone not null
);
create index if not exists balance_checks_account on balance_checks (bank_account_id, checked_at desc);
