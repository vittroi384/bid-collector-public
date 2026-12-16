# 아코스쿨 영업관리 — 입찰·지원사업 공고 수집과 영업 진행 관리 (v4.0)

![Java](https://img.shields.io/badge/Java-21-ED8B00?logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.2-6DB33F?logo=springboot&logoColor=white)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-17-4169E1?logo=postgresql&logoColor=white)
![Flyway](https://img.shields.io/badge/Flyway-CC0200?logo=flyway&logoColor=white)
![three.js](https://img.shields.io/badge/three.js-r187-000000?logo=threedotjs&logoColor=white)
![Grafana](https://img.shields.io/badge/Grafana-VictoriaMetrics-F46800?logo=grafana&logoColor=white)
![Docker](https://img.shields.io/badge/Docker-2496ED?logo=docker&logoColor=white)
![AWS](https://img.shields.io/badge/AWS-EC2%20%C2%B7%20S3-FF9900?logo=amazonwebservices&logoColor=white)

공공 API와 기관 게시판 12곳의 **입찰·지원사업 공고를 모아 → 정제·분류하고 → 회사 관련 공고만 추천순으로 보여 주고 → 영업 진행(관심 → 검토 → 제출 → 수주)까지** 관리하는 사내 영업관리 시스템입니다.
2026년 5월부터 영업팀이 쓰던 Apps Script 수집기(v1.0~v2.0)를 GCP(v3.0)와 AWS 통합(v3.x)을 거쳐 v4.0에서 Spring Boot로 다시 만들었습니다.

공개판입니다. 회사 영업 기준(키워드 목록·추천 가중치)은 예시 값으로 바꿨고, 실제 응답 테스트 자료의 담당자 연락처는 지웠습니다. 비공개 저장소에서 옮겨 온 사본이라 커밋 이력이 압축되어 있습니다.

<img src="assets/login.gif" alt="로그인 화면(PC)" width="70%"> <img src="assets/login-375.gif" alt="로그인 화면(모바일)" width="21%">

<sub>로그인 화면, three.js 3D 장면(공용 렌더러 하나, 화면 밖이면 멈춤, 움직임 줄이기 설정 존중) · PC 1440px / 모바일 375px</sub>

## 스크린샷

| | |
|---|---|
| **공고 목록** — 회사 관련만 기본, 강원제한·소액수의·강원교육 표시, 추천순 ![공고](assets/notices.png) | **공고 상세** — 마감·금액·첨부·같은 공고 다른 출처, 오른쪽 영업 진행 ![상세](assets/detail.png) |
| **파이프라인** — 관심 → 검토중 → 제출 → 수주/탈락/포기 ![파이프라인](assets/board.png) | **일정** — 마감·제출 달력, .ics 내려받기 ![일정](assets/calendar.png) |
| **수집 현황** — 출처별 상태·건수·마지막 성공 ![수집](assets/collect.png) | **모바일** — 375px 하단 탭 구성 ![모바일](assets/mobile.png) |

> 공고 그림은 공개된 공공 공고이고, 파이프라인·상세의 영업 기록은 예시 데이터입니다.

## 주요 기능

- **수집 12곳**: 나라장터 입찰(용역·물품·공사·외자)·사전규격·낙찰, 기업마당, 보조금24, 국고보조 공모, K-Startup, KOCCA, 과기정통부, 강원도청, 강원테크노파크, 강원 교육지원청 게시판
- **정제**: 출처마다 다른 필드·날짜 형식을 한 형식으로, 제외 키워드·분야 키워드로 분류, 강원 지역제한·소액수의·강원 교육기관 표시
- **회사 관련만 기본**: 분야 키워드가 있거나 강원 관련인 공고만 목록·통계·엑셀·달력에 기본 표시, 스위치로 전체 보기
- **중복 정리**: 나라장터 차수 통합(정정·취소 표시), 사전규격 ↔ 본공고 연결, 출처가 다른 같은 공고 묶기
- **마감일 보완**: API에 마감이 없으면 상세 페이지·한글(hwpx)·PDF 첨부에서 접수 마감을 찾고, 그림뿐인 공고는 OCR 후 "마감 확인 필요" 표시
- **영업 진행**: 관심 등록, 단계 이동(끌어 놓기·메뉴), 담당자, 메모, 써 낸 금액, 이력, 수주율
- **일정·저장 검색·엑셀**: 마감 달력(.ics), 조건 저장과 새 공고 수, 지금 조건 그대로 엑셀
- **기관 페이지**: 기관별 공고·낙찰 이력
- **AI 공고 판정(선택, Claude API)**: 수집이 끝날 때마다 새 공고를 싼 모델(Haiku)이 제목·기관으로 1차로 거르고, 걸린 것만 깊은 모델(Opus)이 첨부 공고문까지 읽어 점수(0~100)·추천/검토/제외·맞는 점·걸리는 점을 남김. 목록에 "AI 추천" 필터, 회사 정보 화면의 "AI 참고 글"을 근거로 판단. 하루 상한·월 예산(추정 금액)으로 멈춤, 키가 없으면 전부 꺼짐
- **서식·제안서 초안(선택)**: 공고 화면 버튼 → 첨부 한글 서식(hwp·hwpx)의 빈 칸을 회사 정보로 채운 hwpx와 제안서 초안 hwpx, 확인할 것 목록을 zip으로. 모르는 값은 `[확인 필요]`, 원본 서식은 값만 넣고 그대로(python-hwpx)
- **참가 자격 판정**: 나라장터 면허 제한·참가 지역을 회사 정보(면허·지역)와 맞춰 자격 맞음·없음·면허 확인 필요를 표시하고 추천 점수에 반영
- **써 낼 금액 참고**: 기초 금액 × 낙찰하한율, 같은 수요기관의 지난 평균 낙찰률로 어림 금액 표시
- **제출 체크리스트**: 영업 건마다 제출 서류 목록, 회사 정보의 기본 서류에서 시작
- **보고**: 일일(새 관련 공고·3일 안 마감 영업·저장 검색 새 공고·수집 문제)·월간(관심·제출·수주·수주율, 사람별 표) 보고, SMTP를 설정하면 메일로 발송
- **키워드 관리**: 화면에서 추가·삭제하면 이미 모은 공고에 바로 다시 분류, 적는 동안 최근 90일 공고 중 새로 걸리는(빠지는) 수와 예시 미리 보기, 같이 자주 나오는 말 추천, 띄어쓰기만 다른 키워드 막기(두 글자 이하 한글 키워드는 붙어 있을 때만 맞춤)
- **공고 한 건 숨기기**: 키워드로 거르기 애매한 공고를 "관련 없음"으로 숨기고 되돌리기, 다시 분류·다시 수집에도 유지
- **이 기기에서 로그인 유지**: 폰·PC에서 한 번 로그인하면 계속 유지(쓸 때마다 기한 1년 연장), 로그아웃은 그 기기만, 비밀번호 바꾸기·계정 끄기로 모든 기기 끊김
- **운영**: 출처별 실행 기록, 수집 실패 알림 띠, 활동 기록, 화면 자바스크립트 오류 기록(기기·화면 크기와 함께 활동 기록에), Prometheus 지표 + VictoriaMetrics·Grafana 대시보드
- **화면**: 직접 만든 HTML/JS(프레임워크 없음), 카드형 단순 UI, three.js 3D 장면(공용 렌더러 하나, 화면 밖이면 멈춤, 움직임 줄이기 설정 존중), PC·태블릿·모바일 대응

## 아키텍처

![bid-collector 시스템 아키텍처](assets/architecture.png)

```
[스케줄러 · 지금 수집]
   └─ 출처별 Collector (출처마다 따로 실행·기록)
        ├─ 공공데이터포털 API ─ 나라장터 입찰·사전규격·낙찰, 기업마당, 보조금24, 국고보조, K-Startup, 과기정통부
        ├─ KOCCA API (별도 키)
        └─ 게시판·RSS(robots 확인, 1초 간격) ─ 강원도청, 강원TP, 교육지원청
            └─ 상세·첨부(hwpx·PDF) → 마감 추출 → (그림이면) OCR
   → NoticeDraft (한 형식) → 키워드 분류 · 표시 → PostgreSQL (출처+공고키 유일)
   → 연결 정리: 차수 통합 · 사전규격 연결 · 같은 공고 묶기

[브라우저] ─ 세션 로그인·기기 로그인 유지·CSRF ─ Spring MVC API ─ 공고·영업·일정·통계·키워드·수집·활동
[지표] /actuator/prometheus → VictoriaMetrics → Grafana

배포: AWS EC2 한 대 · Docker Compose(앱 + PostgreSQL + Caddy) · 백업 S3
```

## 데이터 모델 (ERD)

테이블 17개 · 뷰 1 — 공고(핵심) / 수집·분류 / 연결·낙찰 / 영업 진행 / 계정·운영 / AI(`notice_ai` · `ai_usage` · `ai_draft`, V37). 아래 그림은 AI 표를 더하기 전 것.

![ERD](assets/erd.png)

- `notice` 가 중심. `(source, source_key)` 유일 키로 upsert, 받은 원본 한 건을 `raw` 로 보관
- 사전규격 ↔ 본공고는 원본 번호로 만든 **생성 열 2개 + 뷰**(`prespec_link`)로 연결(채우는 코드 없음)
- 여러 출처 같은 공고 묶음(`notice_dup`)은 수집이 끝날 때마다 통째로 다시 계산
- 영업 진행은 공고 하나에 딜 하나(`deal.notice_id` 유일), 단계 이력에서 수주율 계산

## 데이터 흐름

수집 한 번이 **구간 계산 → 출처별 fetch → 상세 쪽 마감 보완 → NoticeDraft → 키워드 분류 → upsert → 실행 기록 → 같은 공고 묶기** 순서로 지나갑니다.

![수집 흐름](assets/flow-collect.png)

설계 결정 18건, 데이터 모델·흐름 설명, 배포 구성, 알려진 한계는 [`docs/DESIGN.md`](docs/DESIGN.md) 에 정리했습니다.

## 설계 결정

| 영역 | 결정 |
|---|---|
| 수집 단위 | 출처마다 트랜잭션·실행 기록을 따로 둠 → 한 곳 장애가 다른 곳을 막지 않고, 실패한 출처는 다음 실행에서 그 구간을 다시 받음(겹침 60분) |
| 멱등 적재 | `(source, source_key)` 유일 키로 upsert → 같은 구간을 다시 받아도 한 건 |
| 키 인코딩 | 공공데이터포털 키의 `+ / =` 를 값으로 인코딩(그대로 보내면 '등록되지 않은 키') |
| 나라장터 조회 구간 | 명세는 7일 이내지만 정확히 7일도 거부되는 것을 실측 → 6일씩 나눠 조회 |
| 관련 공고 정의 | 한 곳(`Relevance`)에 두고 목록·통계·엑셀·저장 검색·달력이 같이 씀 |
| 같은 공고 묶기 | 제목 유사도 0.8 + 기관 겹침 + 마감 36시간 이내로 보수적으로 → 잘못 묶어 숨기는 것보다 두 번 보이는 쪽을 택함 |
| 수집 예절 | robots.txt 확인, 사이트당 1초 이상 간격. 자동 수집이 막힌 학교장터는 수집하지 않고 바로 가기만 둠 |
| 개인정보 | 낙찰 응답의 대표자·전화·주소는 저장 전에 제거 |
| 스키마 | Flyway 마이그레이션, 키워드도 마이그레이션으로 시작값을 넣고 이후는 화면에서 관리 |

## 테스트

- 자동 테스트 286개: 단위 테스트 + Testcontainers(PostgreSQL) 통합 테스트
- 출처 응답은 실제 호출로 받은 응답을 테스트 자료로 사용
- `./gradlew liveCheck` — 실제 API로 한 번 수집해 출처별 결과 표를 만드는 점검(평소 테스트에서는 제외)

## 실행

```bash
docker compose up -d                 # 로컬 PostgreSQL (127.0.0.1:54329)
export BID_DATA_GO_KR_KEY=...        # 공공데이터포털 키 (키 파일은 저장소 밖에 둠)
export BID_KOCCA_KEY=...
export BID_ADMIN_USERNAME=admin BID_ADMIN_PASSWORD=...   # 첫 관리자
./gradlew bootRun                    # http://localhost:8080
```

- 예시 데이터로 보기: `./gradlew bootRun --args='--spring.profiles.active=demo'` — 가짜 공고·영업 기록과 계정(demo-admin 등, 비밀번호 `demo-pass-1234`)을 한 번 넣음(`DemoDataSeeder`)
- OCR(선택): `BID_OCR_COMMAND`(tesseract 경로), `BID_OCR_TESSDATA`. 없으면 OCR 없이 동작
- AI(선택): `BID_ANTHROPIC_API_KEY`(없으면 AI 기능 전부 꺼짐), `BID_AI_SCREEN_MODEL`(기본 claude-haiku-5-5)·`BID_AI_DEEP_MODEL`(기본 claude-opus-5-5)·`BID_AI_JUDGE_PER_DAY`(40)·`BID_AI_MONTHLY_BUDGET_USD`(100)
- 한글 서식(선택): `BID_HWP_PYTHON` — python-hwpx 7.3.2 가 깔린 파이썬(기본 python3). 없으면 .hwp 읽기·서식 초안만 꺼짐
- 모니터링(선택): `monitoring/docker-compose.yml` — VictoriaMetrics + Grafana

## 버전

| 버전 | 시기 | 구성 |
|---|---|---|
| v1.0 → v2.0 | 2026.05~ | Google Apps Script + 시트 + Looker Studio, 6개 출처 |
| v3.0 | | GCP Cloud Run(수집) + BigQuery(적재) |
| v3.x | 2026.09~10 | 비용·관리 통합을 위해 강사관리 시스템과 같은 AWS EC2로 이전 |
| v4.0 | 2026.12 | Spring Boot 재구축, 출처 12곳, 영업관리 화면 |
| v4.1 | 2026.12 | AI 공고 판정·서식 초안(Claude API, python-hwpx), 안드로이드 앱(TWA) |

그림의 기술 로고는 [Simple Icons](https://simpleicons.org)(CC0), 일반 아이콘은 [Lucide](https://lucide.dev)(ISC)를 썼습니다.
