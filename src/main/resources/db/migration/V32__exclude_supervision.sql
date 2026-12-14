-- 공개판: 키워드는 예시 값. 실제 운영 목록은 비공개
-- 제외 키워드 하나 추가
insert into keyword_rule (kind, category, word) values ('EXCLUDE', null, '폐기물') on conflict do nothing;
