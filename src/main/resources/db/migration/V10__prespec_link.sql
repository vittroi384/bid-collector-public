-- 사전규격 → 본공고 연결 (작업자 A, 12-14)
-- 원본(raw)에 이미 있는 번호로 잇는다. 따로 채우는 코드 없이 DB 가 저장·수정 때마다 계산한다(생성 열).
--   본공고(G2B) raw.bfSpecRgstNo      = 사전규격(G2B_PRESPEC) source_key
--   사전규격 raw.bidNtceNoList(쉼표)  ∋ 본공고 source_key
-- 원본이 JSON 이 아니어도 저장이 막히지 않게 읽기 실패는 null 로.
create function bid_try_jsonb(t text) returns jsonb
    language plpgsql immutable as
$$
begin
    return t::jsonb;
exception when others then
    return null;
end;
$$;

alter table notice add column bf_spec_no text generated always as (
    case when source = 'G2B' then nullif(bid_try_jsonb(raw) ->> 'bfSpecRgstNo', '') end) stored;
alter table notice add column bid_ntce_nos text[] generated always as (
    case when source = 'G2B_PRESPEC'
         then array_remove(regexp_split_to_array(coalesce(bid_try_jsonb(raw) ->> 'bidNtceNoList', ''), '[^A-Za-z0-9-]+'), '') end) stored;
create index ix_notice_bf_spec_no on notice (bf_spec_no) where bf_spec_no is not null;

-- 사전규격 id ↔ 본공고 id. 두 길 중 하나만 맞아도 연결
create view prespec_link as
select p.id as prespec_id, g.id as bid_id
from notice p
join notice g on g.source = 'G2B'
             and (g.bf_spec_no = p.source_key or g.source_key = any (p.bid_ntce_nos))
where p.source = 'G2B_PRESPEC';
