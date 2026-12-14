-- 공개판: 키워드는 예시 값. 실제 운영 목록은 비공개
-- 첫 키워드 묶음. 운영 중에는 화면(키워드 관리)에서 고친다.
-- 제목에 들어 있는지로 본다(띄어쓰기·대소문자 무시). 제외가 분야보다 먼저.
-- 주의: '공사' 하나만 넣으면 '한국관광공사 홍보영상' 같은 공고까지 빠져서, 공사 종류를 붙여 넣는다.

insert into keyword_rule (kind, category, word) values
-- 제외: 사업 범위 밖
('EXCLUDE', null, '건축공사'), ('EXCLUDE', null, '청소'), ('EXCLUDE', null, '경비'), ('EXCLUDE', null, '방역'),

-- AI·SW 교육
('CATEGORY', 'AI교육', '인공지능'), ('CATEGORY', 'AI교육', 'AI'), ('CATEGORY', 'AI교육', '코딩'), ('CATEGORY', 'AI교육', 'SW교육'),

-- 영상·콘텐츠
('CATEGORY', '영상제작', '영상'), ('CATEGORY', '영상제작', '콘텐츠 제작'), ('CATEGORY', '영상제작', '촬영'),

-- SW 개발·구축
('CATEGORY', 'SW구축', '시스템 구축'), ('CATEGORY', 'SW구축', '홈페이지'), ('CATEGORY', 'SW구축', '앱 개발'), ('CATEGORY', 'SW구축', '플랫폼'),

-- 행사·운영
('CATEGORY', '행사운영', '행사'), ('CATEGORY', '행사운영', '축제'), ('CATEGORY', '행사운영', '박람회');
