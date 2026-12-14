-- 저장 검색: 사람마다 목록 조건에 이름을 붙여 둔다. "새 공고 N" 은 마지막으로 연 뒤 처음 모은 공고 수
create table saved_search (
    id              bigserial primary key,
    user_id         bigint      not null references app_user (id) on delete cascade,
    name            varchar(30) not null,
    filters         text        not null,   -- 목록 화면 조건(JSON). 서버가 다시 풀어 건수를 센다
    last_opened_at  timestamptz,
    created_at      timestamptz not null default now()
);
create unique index uq_saved_search_name on saved_search (user_id, lower(name));
