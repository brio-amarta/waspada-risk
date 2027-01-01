create table checks (
    id uuid primary key,
    sender varchar(6) not null,
    recipient varchar(6) not null,
    amount bigint not null check (amount > 0),
    attempts integer,
    reason text,
    decision text check (decision in ('ALLOW', 'BLOCK', 'REVIEW')),
    created_at timestamptz not null default now(),
    check (sender <> recipient)
);
create index checks_timeline on checks (created_at desc);
create index review_queue on checks (created_at) where decision='REVIEW';
create table reviews (
    check_id uuid primary key references checks,
    outcome text not null check (outcome in ('ALLOW','BLOCK')),
    analyst text not null,
    note varchar(240) not null,
    reviewed_at timestamptz not null default now()
);
