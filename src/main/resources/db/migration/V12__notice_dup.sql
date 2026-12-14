-- 여러 출처에 올라온 같은 공고 묶음 (작업자 A, 12-14)
-- 수집이 끝날 때마다 통째로 다시 계산한다(link.DuplicateGroups). 묶인 공고만 줄이 있다.
-- group_id = 묶음 안 가장 작은 공고 id, is_primary = 목록에서 대표로 보일 한 줄(정보가 가장 많은 것)
create table notice_dup (
    notice_id   bigint  primary key references notice (id) on delete cascade,
    group_id    bigint  not null,
    is_primary  boolean not null
);
create index ix_notice_dup_group on notice_dup (group_id);
