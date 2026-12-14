-- 공개판: 키워드는 예시 값. 실제 운영 목록은 비공개
-- 실데이터에서 분야가 안 붙은 제목을 보고 있는 분야의 빠진 말을 채운다.
-- 화면에서 같은 말을 이미 넣었으면 건너뛴다. 이미 모은 공고에는 키워드 화면의 "다시 분류"(IngestService.reclassifyAll)로 적용한다.

insert into keyword_rule (kind, category, word) values
('CATEGORY', '교육운영', '이러닝'), ('CATEGORY', 'SW구축', 'LMS'), ('CATEGORY', '행사운영', '세미나'),
('EXCLUDE', null, '승강기'), ('EXCLUDE', null, '교복')
on conflict do nothing;
