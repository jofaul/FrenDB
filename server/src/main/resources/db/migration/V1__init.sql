-- FrenDB sync server schema.
--
-- Every data row belongs to an account and carries:
--   updated_at  the device's edit time (epoch millis), compared for last-write-wins
--   deleted     true for a tombstone (deleted rows are kept so every device learns about them)
--   seq         the account's change number when the row was last written; a pull returns
--               rows with seq > the device's cursor

create table account (
    id         uuid primary key,
    name       text        not null unique,
    token_hash text        not null unique,
    -- Last change number handed out for this account (the newest cursor).
    last_seq   bigint      not null default 0,
    created_at timestamptz not null default now()
);

create table entity_types (
    account_id  uuid    not null references account (id) on delete cascade,
    name        text    not null,
    description text,
    updated_at  bigint  not null,
    deleted     boolean not null default false,
    seq         bigint  not null,
    primary key (account_id, name)
);
create index entity_types_seq on entity_types (account_id, seq);

create table entities (
    account_id uuid    not null references account (id) on delete cascade,
    id         uuid    not null,
    creator_id uuid    not null,
    name       text    not null,
    type       text    not null,
    details    text,
    updated_at bigint  not null,
    deleted    boolean not null default false,
    seq        bigint  not null,
    primary key (account_id, id)
);
create index entities_seq on entities (account_id, seq);
create index entities_live_type on entities (account_id, type) where not deleted;

create table connections (
    account_id        uuid    not null references account (id) on delete cascade,
    id                uuid    not null,
    creator_id        uuid    not null,
    entity_a          uuid    not null,
    entity_b          uuid    not null,
    connecting_entity uuid    not null,
    start_date        date,
    end_date          date,
    details           text,
    updated_at        bigint  not null,
    deleted           boolean not null default false,
    seq               bigint  not null,
    primary key (account_id, id)
);
create index connections_seq on connections (account_id, seq);
create index connections_live on connections (account_id) where not deleted;
