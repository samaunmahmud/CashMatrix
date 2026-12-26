-- An account whose transactions come from a statement file rather than from Plaid. Plaid covers most
-- UK banks but not all of them, and not everyone wants to connect their bank at all; a camt.053
-- statement (the ISO 20022 format every bank can export) brings the same data in by hand.
alter table bank_accounts
    alter column plaid_access_token drop not null,
    alter column plaid_item_id drop not null,
    alter column plaid_account_id drop not null;

-- PLAID or STATEMENT. Only Plaid accounts are asked for updates; a statement account waits for the
-- next file.
alter table bank_accounts
    add column if not exists source varchar(16) not null default 'PLAID',
    add column if not exists iban varchar(34);
-- The default was only there to fill the accounts that already exist; every new one says what it is,
-- and leaving it on the column would make the schema differ from the entity.
alter table bank_accounts alter column source drop default;

-- One statement account per IBAN per user, so importing the same bank twice adds to the account
-- instead of making another one.
create unique index if not exists bank_accounts_user_iban on bank_accounts (user_id, iban)
    where iban is not null;

-- The bank's own reference for an entry (its AccountServicerReference, or its EndToEndId when there
-- is none). Importing the same file twice must not double the money, and statements overlap by
-- design: a month's file repeats what a mid-month file already carried.
alter table transactions
    add column if not exists external_ref varchar(140),
    add column if not exists source varchar(16) not null default 'PLAID';
alter table transactions alter column source drop default;

create unique index if not exists transactions_account_external_ref
    on transactions (bank_account_id, external_ref) where external_ref is not null;
