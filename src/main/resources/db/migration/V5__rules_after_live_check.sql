-- 공개판: 키워드는 예시 값. 실제 운영 목록은 비공개
-- 첫 실제 수집을 보고 고친 키워드: 행정 글·결과 발표 제외, 일반 교육 운영 분야 추가

insert into keyword_rule (kind, category, word) values
('EXCLUDE', null, '공시송달'), ('EXCLUDE', null, '선정결과'), ('EXCLUDE', null, '합격자');

insert into keyword_rule (kind, category, word) values
('CATEGORY', '교육운영', '교육 운영'), ('CATEGORY', '교육운영', '교육과정'), ('CATEGORY', '교육운영', '특강');
