-- 2026-12-15 공고 한 건만 "관련 없음"으로 숨기기. 키워드 다시 적용·다시 수집에도 유지된다
alter table notice add column hidden_by bigint references app_user (id) on delete set null;
alter table notice add column hidden_at timestamptz;
