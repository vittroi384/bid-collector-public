-- 2026-12-15 고도화: 회사 정보(자격 판정·기본 서류·보고 받는 사람), 제출 체크리스트, AI 요약 보관

-- 회사 정보는 한 줄만(id = 1). 면허·업종은 나라장터 면허제한명 그대로("소프트웨어사업자/1468") 또는 이름·코드만 적어도 맞춘다.
create table company_profile (
    id                 smallint    primary key check (id = 1),
    licenses           text[]      not null default '{}',
    regions            text[]      not null default '{강원}',
    checklist_template text[]      not null default '{}',
    report_recipients  text[]      not null default '{sales@example.com}',
    daily_report       boolean     not null default true,
    monthly_report     boolean     not null default true,
    updated_by         bigint      references app_user (id),
    updated_at         timestamptz not null default now()
);
insert into company_profile (id, checklist_template) values (1, '{사업자등록증,법인 등기부등본,국세 완납증명서,지방세 완납증명서,4대보험 완납증명서,실적증명서,입찰참가신청서,청렴계약이행서약서}');

-- 제출 준비 체크리스트(딜마다)
create table deal_checklist_item (
    id         bigserial    primary key,
    deal_id    bigint       not null references deal (id) on delete cascade,
    text       varchar(200) not null,
    done       boolean      not null default false,
    done_by    bigint       references app_user (id),
    done_at    timestamptz,
    sort       int          not null default 0,
    created_at timestamptz  not null default now()
);
create index ix_checklist_deal on deal_checklist_item (deal_id, sort, id);

-- 공고문 AI 요약(한 번 만들면 보관, 다시 만들기로 덮어씀)
create table notice_summary (
    notice_id   bigint       primary key references notice (id) on delete cascade,
    content     text         not null,   -- JSON(요약·과업·자격·제출 서류·평가·주의)
    source_file varchar(300),
    model       varchar(60)  not null,
    created_by  bigint       references app_user (id),
    created_at  timestamptz  not null default now()
);
