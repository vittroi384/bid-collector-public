-- 낙찰 결과 (조달청 나라장터 낙찰정보서비스, 작업자 A, 12-14)
-- 한 줄 = 공고번호 + 차수 + 분류번호(분할 발주) + 재입찰번호. 공고와는 공고번호(notice.source_key, 출처 G2B)로 잇는다.
-- 개인정보(대표자명·주소·전화·담당자)는 저장하지 않는다. 원본에서도 뺀 뒤 넣는다.
create table award (
    id              bigserial primary key,
    bid_ntce_no     varchar(40)  not null,
    bid_ntce_ord    varchar(5)   not null default '000',
    bid_clsfc_no    varchar(5)   not null default '0',
    rbid_no         varchar(5)   not null default '000',
    division        varchar(10),            -- 용역·물품
    title           text         not null,
    demand_org      text,                   -- 수요기관 (낙찰 목록에는 공고기관 이름이 없음)
    demand_org_code varchar(20),
    winner          text,                   -- 최종낙찰업체명
    winner_bizno    varchar(20),            -- 사업자등록번호
    amount          bigint,                 -- 최종낙찰금액(원)
    rate            numeric(7, 3),          -- 최종낙찰률(%)
    bidders         int,                    -- 참가업체수
    opened_at       timestamptz,            -- 실개찰일시
    final_date      date,                   -- 최종낙찰일자
    registered_at   timestamptz,            -- 등록일시
    raw             text         not null,
    first_seen_at   timestamptz  not null default now(),
    updated_at      timestamptz  not null default now(),
    constraint uq_award unique (bid_ntce_no, bid_ntce_ord, bid_clsfc_no, rbid_no)
);
create index ix_award_ntce_no on award (bid_ntce_no);
create index ix_award_opened on award (opened_at desc);
create index ix_award_winner on award (winner);
