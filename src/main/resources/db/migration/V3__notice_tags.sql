-- 순위·필터용 표시 (강원제한, 소액수의, PQ 등). 정해 둔 말은 notice/Tags.java
alter table notice add column tags text[] not null default '{}';
create index ix_notice_tags on notice using gin (tags);
