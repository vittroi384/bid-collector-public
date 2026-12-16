-- 2026-12-16 AI 판정·서식 초안(대표님 요청으로 다시 붙임, 키 BID_ANTHROPIC_API_KEY 가 있을 때만 동작)

-- 회사 정보에 AI 가 참고할 글(회사 소개·실적·가능 분야). 나중에 구글 드라이브 문서로 바꿀 자리
alter table company_profile add column ai_context text not null default '';

-- 공고마다 AI 판정. 1차(screen: 제목·기관만 보고 거르기) → 걸린 것만 2차(judge: 첨부 공고문까지 읽고 점수)
create table notice_ai (
    notice_id      bigint      primary key references notice (id) on delete cascade,
    screened_at    timestamptz not null,
    screen_pass    boolean     not null,
    screen_reason  text,
    judged_at      timestamptz,
    score          smallint    check (score between 0 and 100),
    verdict        varchar(10),          -- 추천 / 검토 / 제외
    reason         text,
    fit            text[]      not null default '{}',
    risks          text[]      not null default '{}',
    doc_name       text,                 -- 2차에서 읽은 첨부 이름(없으면 목록 정보만)
    model          varchar(40)
);
create index notice_ai_score on notice_ai (score) where score is not null;

-- AI 호출 한 번마다 한 줄(토큰·추정 금액). 월 예산·하루 상한·화면·그라파나가 여기서 센다
create table ai_usage (
    id                 bigserial     primary key,
    at                 timestamptz   not null,
    purpose            varchar(20)   not null,   -- screen / judge / draft
    model              varchar(40)   not null,
    notice_id          bigint,
    input_tokens       bigint        not null default 0,
    output_tokens      bigint        not null default 0,
    cache_read_tokens  bigint        not null default 0,
    cache_write_tokens bigint        not null default 0,
    cost_usd           numeric(12,6) not null default 0,
    ok                 boolean       not null,
    error              text
);
create index ai_usage_at on ai_usage (at);

-- 서식 초안 작업(버튼 → 뒤에서 만들고 → 다 되면 zip 내려받기). 결과는 공고마다 가장 최근 것만 쓰지만 기록은 남김
create table ai_draft (
    id            bigserial   primary key,
    notice_id     bigint      not null references notice (id) on delete cascade,
    requested_by  bigint      references app_user (id),
    requested_at  timestamptz not null,
    status        varchar(10) not null,       -- QUEUED / RUNNING / DONE / FAILED
    finished_at   timestamptz,
    message       text,                       -- 실패 이유 또는 "서식 3개 채움, 확인 필요 5칸" 같은 요약
    file_name     text,
    result        bytea
);
create index ai_draft_notice on ai_draft (notice_id, requested_at desc);
