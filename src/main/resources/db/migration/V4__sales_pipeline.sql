-- 영업팀 계정과 영업 진행(딜). 공고 하나에 딜 하나.
-- 상태: INTEREST 관심 → REVIEW 검토중 → SUBMITTED 제출 → WON 수주 / LOST 탈락 / DROPPED 포기

create table app_user (
    id             bigserial primary key,
    username       varchar(50)  not null,   -- 소문자로 저장
    password_hash  varchar(100) not null,
    display_name   varchar(50)  not null,
    role           varchar(10)  not null check (role in ('ADMIN', 'MEMBER')),
    active         boolean      not null default true,
    created_at     timestamptz  not null default now()
);
create unique index uq_app_user_username on app_user (lower(username));

create table deal (
    id           bigserial primary key,
    notice_id    bigint       not null references notice (id) on delete cascade,
    status       varchar(12)  not null check (status in ('INTEREST', 'REVIEW', 'SUBMITTED', 'WON', 'LOST', 'DROPPED')),
    assignee_id  bigint       references app_user (id),
    bid_amount   bigint,       -- 우리가 써 낸 금액(원), 모르면 비움
    due_date     date,         -- 우리 내부 마감(제안서 준비 등), 비우면 공고 마감만 봄
    created_by   bigint       references app_user (id),
    created_at   timestamptz  not null default now(),
    updated_at   timestamptz  not null default now(),
    constraint uq_deal_notice unique (notice_id)
);
create index ix_deal_status on deal (status);
create index ix_deal_assignee on deal (assignee_id);

create table deal_note (
    id          bigserial primary key,
    deal_id     bigint      not null references deal (id) on delete cascade,
    author_id   bigint      not null references app_user (id),
    body        text        not null check (length(btrim(body)) > 0),
    created_at  timestamptz not null default now()
);
create index ix_deal_note_deal on deal_note (deal_id, created_at);

-- 상태가 바뀔 때마다 한 줄. 수주율·단계별 머문 시간은 여기서 계산한다
create table deal_status_history (
    id           bigserial primary key,
    deal_id      bigint      not null references deal (id) on delete cascade,
    from_status  varchar(12),   -- 처음 만들 때는 비움
    to_status    varchar(12) not null,
    changed_by   bigint      references app_user (id),
    changed_at   timestamptz not null default now()
);
create index ix_deal_history_deal on deal_status_history (deal_id, changed_at);
create index ix_deal_history_to on deal_status_history (to_status, changed_at);
