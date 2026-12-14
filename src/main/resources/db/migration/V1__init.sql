-- 모은 공고. 출처 + 출처 안 고유번호가 같으면 같은 공고 → DB 가 중복을 막는다
create table notice (
    id             bigserial primary key,
    source         varchar(20)  not null,
    source_key     varchar(120) not null,
    title          text         not null,
    organization   text,
    demand_org     text,
    kind           text,          -- 업무구분·공고종류 (물품·용역·지원사업 등)
    region         text,
    posted_at      timestamptz,
    deadline_at    timestamptz,
    detail_url     text,
    amount         bigint,        -- 원 단위, 모르면 비움
    categories     text[]       not null default '{}',
    excluded       boolean      not null default false,
    excluded_by    text,          -- 어떤 제외 키워드에 걸렸는지
    raw            text         not null,  -- 받은 원본 한 건 (필드가 바뀌어도 다시 풀 수 있게)
    first_seen_at  timestamptz  not null default now(),
    last_seen_at   timestamptz  not null default now(),
    updated_at     timestamptz  not null default now(),
    constraint uq_notice_source_key unique (source, source_key)
);
create index ix_notice_deadline on notice (deadline_at) where excluded = false;
create index ix_notice_posted on notice (posted_at desc);

-- 제외 키워드(category 비움)와 분야 키워드. 화면에서 고친다
create table keyword_rule (
    id          bigserial primary key,
    kind        varchar(10) not null check (kind in ('EXCLUDE', 'CATEGORY')),
    category    text,
    word        text        not null,
    created_at  timestamptz not null default now(),
    check ((kind = 'EXCLUDE' and category is null) or (kind = 'CATEGORY' and category is not null))
);
create unique index uq_keyword_rule on keyword_rule (kind, coalesce(category, ''), lower(word));

-- 출처별 수집 한 번의 기록. 다음 수집 구간도 여기서 정한다
create table collection_run (
    id           bigserial primary key,
    source       varchar(20) not null,
    status       varchar(10) not null check (status in ('RUNNING', 'SUCCESS', 'FAILED', 'SKIPPED')),
    window_from  timestamptz,
    window_to    timestamptz,
    fetched      int not null default 0,
    inserted     int not null default 0,
    updated      int not null default 0,
    message      text,
    started_at   timestamptz not null default now(),
    finished_at  timestamptz
);
create index ix_collection_run_source on collection_run (source, started_at desc);
