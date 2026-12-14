-- 사용자 활동 기록: 누가·언제·무엇을·어디에. 지우거나 고치지 않고 쌓기만 한다
create table audit_log (
    id        bigserial primary key,
    at        timestamptz not null default now(),
    user_id   bigint      references app_user (id) on delete set null,
    username  varchar(50),            -- 로그인 실패처럼 계정이 없을 때도 남기려고 따로 적음
    action    varchar(30) not null,
    target    text,
    detail    text
);
create index ix_audit_log_at on audit_log (at desc, id desc);
create index ix_audit_log_user on audit_log (user_id, at desc);
create index ix_audit_log_action on audit_log (action, at desc);
