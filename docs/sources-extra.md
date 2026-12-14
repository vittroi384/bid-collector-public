# 추가 수집 후보 조사 (sources.md 보완)

조사일: 2026-12-14
범위: `sources.md`의 6곳(나라장터 입찰공고, 기업마당, 보조금24, 기획예산처 국고보조 공모, K-Startup, KOCCA)은 다시 조사하지 않았다.
방법: 공식 누리집과 data.go.kr 상세 페이지(Swagger 포함)를 직접 받아서 읽었다. 나라장터 참고문서(`조달청_OpenAPI참고자료_나라장터_입찰공고정보서비스_1.3_261110.docx`)는 data.go.kr에서 내려받아 확인했다. 키는 신청하지 않았다. 따라서 실제 데이터 응답은 아직 확인하지 않았다.
표기: 공식 자료로 확인하지 못한 내용에는 **[미확인]**을 붙였다. "HTML만 있음"은 API·RSS를 찾지 못했다는 뜻이다. 스크래핑을 제안하는 것은 아니다.

---

## 0. 한눈에 보기

| # | 후보 | API/RSS | 키 | 관련도 | 기존 출처와 겹침 |
|---|---|---|---|---|---|
| A | **나라장터 입찰공고: 강원 지역제한·소액 필터** (기존 API를 더 깊게 쓰는 방법) | Open API (기존과 같음) | data.go.kr | **높음** | 기존 1번과 같은 API |
| B | **조달청 나라장터 사전규격정보서비스** | Open API | data.go.kr, 자동승인 | 중상 | 입찰공고보다 먼저 올라오는 정보. 나중에 같은 건이 입찰공고로 다시 나옴 |
| C | **강원특별자치도청 공고/고시 RSS** | RSS 1.0 (확인됨) | 없음 | 중간 | 기업마당과 일부 겹침 [미확인] |
| D | **학교장터(S2B) 견적요청/소액수의공고 현황** | **HTML만 있음** | - | 높음 (단, API 없음) | 나라장터와 별개 시스템 |
| E | 과학기술정보통신부 사업공고 | Open API | data.go.kr, 자동승인 | 중간 | 기업마당과 일부 겹칠 수 있음 [미확인] |
| F | 중소벤처기업부 사업공고 | Open API | data.go.kr, 운영 단계 심의승인 | 낮음~중간 | 기업마당과 많이 겹칠 것으로 보임 [미확인] |
| G | 중소벤처기업부 공고목록정보 | LINK형 API (엔드포인트가 페이지에 없음) | data.go.kr, 운영 단계 심의승인 | 낮음 | 기업마당과 겹칠 것으로 보임 [미확인] |
| H | 한국지역정보개발원 입찰정보(지방공기업, 클린아이) | Open API | data.go.kr, 운영 단계 심의승인 | 낮음~중간 | 나라장터와 겹칠 수 있음 [미확인] |
| I | 강원테크노파크 모집공고·계약공고 | **HTML만 있음** | - | 중상 | 기업마당에는 일부만 올라옴 (확인) |
| J | 강원정보문화산업진흥원(GICA) 공지·입찰공고 | **HTML만 있음** | - | **높음** | 입찰은 나라장터에도 올라옴 (아래 근거) |
| K | 강원특별자치도경제진흥원 사업공고 | RSS **꺼져 있음** (확인) | - | 중간 | **기업마당에 많이 올라옴 (확인)** |
| L | 강원창조경제혁신센터 | HTML만 있음 [미확인] | - | 중간 | K-Startup과 겹치는지 [미확인] |
| M | 강원특별자치도교육청 | 실시간 API 없음. data.go.kr에 연 1회 갱신하는 게시물 목록 파일만 있음 | - | 중간 (데이터는 쓸모 없음) | 교육청 입찰은 나라장터·S2B로 감 |
| N | 춘천·원주·강릉 시청 고시/공고 | RSS 찾지 못함 | - | 낮음 | 지원사업은 기업마당에 올라옴 (확인) |
| O | NIPA / NIA / KERIS / 교육부 / 한국과학창의재단 | 공고용 API 없음 (NIPA 글로벌ICT포털 공지 API만 있음) | - | 중간 | 입찰은 나라장터 [미확인] |

---

## A. 나라장터 입찰공고: 소규모 업체에 맞는 필터·정렬 필드

출처: data.go.kr 15129394 Swagger, 참고문서 v1.3 (2026-10-22 개정)
Base: `https://apis.data.go.kr/1230000/ad/BidPublicInfoService02` (기존 `sources.md` 1번과 같음)

### A-1. 서버 쪽 필터: `...PPSSrch02` (검색조건 오퍼레이션)

오퍼레이션은 물품·용역·공사·외자·기타가 각각 따로 있다. 용역은 `/getBidPblancListInfoServcPPSSrch02`, 물품은 `/getBidPblancListInfoThngPPSSrch02`다.

| 파라미터 | 뜻 | 쓰는 법 |
|---|---|---|
| `prtcptLmtRgnCd` | 참가제한지역코드 | 참고문서의 코드표: `42` 강원도, **`51` 강원특별자치도**, `00` 전국(지역제한 없는 공고), `99` 기타. 옛 코드 42와 새 코드 51이 모두 표에 있으므로 **둘 다 조회**해야 한다. 실제로 어느 코드로 등록되는지는 [미확인] |
| `prtcptLmtRgnNm` | 참가제한지역명 | 참고문서: "참가제한지역명 일부 입력시에도 조회 가능" |
| `presmptPrceBgn` / `presmptPrceEnd` | 추정가격 범위(원) | 소액 공고만 받을 때 사용. 상한 금액은 회사가 정할 값이다 |
| `indstrytyCd` / `indstrytyNm` | 업종코드·업종명 | 회사가 보유한 업종(면허)으로 거를 때 사용. 코드 목록은 `조달청_나라장터 업종 및 근거법규서비스`(data.go.kr 15129467)에 있음. 내용은 [미확인] |
| `bidNtceNm` | 공고명 | 키워드("교육", "AI", "영상" 등) |
| `dminsttNm` / `ntceInsttNm` | 수요·공고기관명 | 강원 기관만 볼 때 사용 |
| `bidClseExcpYn` | 입찰마감제외여부 | 마감된 공고를 뺄 때 사용 [값 의미 미확인] |
| `inqryDiv`, `inqryBgnDt`, `inqryEndDt` | 조회 기간 | 7일 한도는 그대로 적용된다 (2026-11-10 공지) |

### A-2. 목록 응답에 있는 정렬·판단용 필드 (용역 목록과 용역 PPSSrch 응답에서 확인)

| 필드 | 뜻 (참고문서 설명) | 쓰는 법 |
|---|---|---|
| `presmptPrce` | 추정가격. 부가세·조달수수료를 뺀 금액(원) | 금액 순위 매기기 |
| `asignBdgtAmt` | 배정예산금액(원) | 추정가격이 비어 있을 때 대신 사용 |
| `cntrctCnclsMthdNm` | 계약체결방법명. 예: 일반경쟁, 제한경쟁, 지명경쟁, **수의계약** | 수의계약 안내공고를 위로 올리기 |
| `sucsfbidMthdNm` | 낙찰방법명. 샘플값: **"소액수의견적(2인 이상 견적 제출)-…"** | 문자열에 "소액수의"가 들어 있으면 소액 건으로 분류 |
| `sucsfbidMthdCd` | 낙찰방법코드 (v1.0부터 한글 1자리+숫자 6자리 형식) | 코드표 [미확인] |
| `rgnLmtBidLocplcJdgmBssNm`·`Cd` | 지역제한입찰소재지판단기준. 샘플값: "본사또는참여지사소재지" | 지역제한 공고인지 알려 주는 보조 신호 |
| `brffcBidprcPermsnYn` | 지사투찰허용여부. "지역제한 공고에 한해서" 쓰인다 | 지역제한 공고인지 알려 주는 보조 신호 |
| `cmmnSpldmdMethdNm`·`Cd` | 공동수급방식명. 예: "공동수급불허" | 단독 응찰이 가능한지 판단 |
| `cmmnSpldmdCorpRgnLmtYn` | 공동수급업체지역제한여부 (Y면 공동수급 구성원도 참가제한지역에 있어야 함) | |
| `cmmnSpldmdAgrmntClseDt` | 공동수급협정마감일시 | |
| `jntcontrctDutyRgnNm1~3`, `rgnDutyJntcontrctRt` | 지역의무공동도급 지역명과 비율(%) | 주로 공사에 해당. 강원 업체에게 가산점이 되는 신호 |
| `bidPrtcptLmtYn` | 입찰참가제한여부 (Y/N) | |
| `indstrytyLmtYn` | 업종(면허)제한여부 | Y이면 면허제한 오퍼레이션으로 허용 업종을 확인 |
| `dsgntCmptYn`, `pqEvalYn`, `tpEvalYn`, `arsltCmptYn` | 지명경쟁, PQ심사, TP심사, 실적경쟁 여부 | Y이면 소규모 업체에게 불리하므로 순위를 내림 |
| `srvceDivNm` | 용역구분: 일반용역 / 기술용역 | |
| `infoBizYn` | 정보화사업여부 | SW 개발 건 식별 |
| `pubPrcrmntLrgClsfcNm`·`MidClsfcNm`·`ClsfcNm` | 공공조달 분류명 | 교육·영상·SW 분류로 거르기 |
| `ntceKindNm` | 등록공고 / 변경공고 / 취소공고 / 재공고 | |
| `intrbidYn` | 국제입찰여부 | Y이면 큰 사업이므로 제외 |

**중소기업 제한 전용 필드는 응답 명세에서 찾지 못했다.** 참고문서에는 "중소기업자간 경쟁물품" 같은 표현이 낙찰방법 문구 안에만 나온다. 중소기업 제한 여부는 `sucsfbidMthdNm`과 공고명 문자열로 판단할 수밖에 없는 것으로 보인다 **[미확인]**.

### A-3. 부가 오퍼레이션

| 오퍼레이션 | 내용 | 비고 |
|---|---|---|
| `/getBidPblancListInfoPrtcptPsblRgn02` | 참가가능지역: `bidNtceNo`, `bidNtceOrd`, `lmtSno`, `prtcptPsblRgnNm`(예: "광주광역시"), `bsnsDivNm`, `rgstDt` | `inqryDiv=1`과 등록일시 범위로 한 번에 모아 받은 뒤 공고번호로 합칠 수 있다. 응답에 지역 **코드**는 없고 이름만 있다 |
| `/getBidPblancListInfoLicenseLimit02` | 면허제한: `lmtGrpNo`, `lcnsLmtNm`, `permsnIndstrytyList`(허용업종목록) | 회사 보유 업종과 맞춰 보는 데 사용 |
| `/getBidPblancListInfo{Thng,Servc,Cnstwk}BsisAmount02` | 기초금액 `bssamt`, `bssamtOpenDt`, 예비가격 범위 | 기초금액은 공개된 뒤에만 나온다 |
| `/getBidPblancJntcontrctDutyRgnListInfo02` | 공동도급의무지역 (v1.3에 추가) | |
| `/getBidPblancIncntvRgnListInfo02` | 가산지역 `incntvRgnNm1~4` (v1.3에 추가) | |

### A-4. 설계 제안

1. 기존 전체 수집(용역·물품, `inqryDiv=1`)은 그대로 유지한다.
2. 같은 구간에 `ServcPPSSrch02`와 `ThngPPSSrch02`를 `prtcptLmtRgnCd=51`과 `42`로 따로 호출해서 "강원 제한" 표시를 붙인다. 또는 `PrtcptPsblRgn02`를 구간 단위로 받아 이름에 "강원"이 들어간 건을 표시해도 된다.
3. 점수: 강원 제한, 수의계약이거나 낙찰방법에 "소액수의" 포함 같은 표시로 순위를 올리고, 지명경쟁·PQ·TP·국제입찰은 내린다.
4. 트래픽: 개발계정 한도가 오퍼레이션별 하루 1,000건이다. 지역 조회를 추가하면 오퍼레이션 수가 늘어나므로 운영계정 전환이 필요하다.
5. 학교의 소액 수의계약 안내공고도 나라장터에 올라온다. 참고문서 샘플이 "문성고등학교 비탈면공사 수의계약 안내공고"(`cntrctCnclsMthdNm=수의계약`)다. 따라서 교육청·학교 수요 일부는 이 API로 받을 수 있다.

---

## B. 조달청 나라장터 사전규격정보서비스

- 공식: https://www.data.go.kr/data/15129437/openapi.do
- Base: `https://apis.data.go.kr/1230000/ao/HrcspSsstndrdInfoService`
- 키: data.go.kr. 승인은 개발·운영 모두 자동승인. 트래픽은 개발계정 1,000건. 형식은 JSON+XML. 등록 2024-07-03, 수정 2026-08-10
- 오퍼레이션 예: `/getPublicPrcureThngInfoServc`(용역 목록), `/getPublicPrcureThngInfoServcPPSSrch`(검색조건. `ntceInsttNm`, `dminsttNm`, `prdctClsfcNoNm`, **`swBizObjYn`**(SW사업 대상 여부), `dtilPrdctClsfcNo` 사용 가능), 기관별·품목별 목록, 규격서 의견 목록
- 내용: 사전규격등록번호, 사업명, 배정예산액, 규격서 파일 (data.go.kr 설명 기준)
- 관련도: **중상**. 본공고보다 먼저 사업 내용과 예산을 알 수 있어서 작은 회사도 준비할 시간이 생긴다. `swBizObjYn`으로 SW 사업만 골라낼 수 있다.
- 겹침: 같은 건이 나중에 입찰공고로 다시 나온다. 입찰공고 응답의 `bfSpecRgstNo`(사전규격등록번호)로 두 건을 연결할 수 있다.
- 지역제한 파라미터는 없다 (Swagger 기준).

## C. 강원특별자치도청 공고/고시 RSS

- 게시판: https://state.gwd.go.kr/portal/bulletin/notification
- **RSS: `https://state.gwd.go.kr/portal/bulletin/notification?mode=rss&articleSeq=0`** (게시판 페이지 스크립트의 `linkRss()`가 이 주소로 보낸다. 직접 호출해서 `text/xml` 응답을 받았다)
- 형식: RSS 1.0 (RDF). 항목은 `title`, `link`(상대경로 `/portal/bulletin/notification?articleSeq=…`), `dc:date`(`YYYY-MM-DD`), `dc:creator`(담당 부서). `description`은 비어 있다.
- 한 번에 20건이 온다. 조사 시점에는 2026-12-09부터 12-14까지의 글이었다. 6시간 주기로 받으면 충분하다. `pageSize` 같은 파라미터로 건수를 늘릴 수 있는지는 [미확인]이고, 시도해 봤지만 그대로 20건이었다.
- 키: 필요 없음.
- 관련도: **중간**. 마을기업 모집, 공모사업 같은 공고가 있지만 도로구역 고시나 공시송달 같은 관련 없는 글이 대부분이다. 제목 키워드로 걸러야 한다.
- 겹침: 도에서 하는 기업 지원사업은 기업마당에 `[강원]` 머리말을 달고 올라온다. 조사 시점에 진행 중인 강원 해시태그 공고가 59건이었다. 도청 공고/고시와 정확히 얼마나 겹치는지는 [미확인].

## D. 학교장터(S2B): 견적요청/소액수의공고 현황

- 운영: The-K 한국교직원공제회 (https://www.s2b.kr)
- 공개 목록: `https://www.s2b.kr/S2BNCustomer/tcmo001.do` ("계약현황 > 견적요청/소액수의공고 현황")는 **로그인 없이 열린다** (확인). 검색 조건은 공고명, 공고번호, 기관명, 공고일, 견적서제출마감일, 거래구분(물품/공사/**용역**), 수의계약 구분(1인/2인), **지역(강원 포함)**이다.
- 다른 목록(입찰공고문 목록, 즉시견적)은 로그인 페이지로 넘어간다 (확인).
- **Open API와 RSS는 찾지 못했다.** data.go.kr에서도 S2B 견적·공고 API는 검색되지 않았다. 교육청들이 올린 학교 계약 "실적" 파일(CSV)만 있다. 응찰하려면 공급업체 등록이 필요하다.
- 관련도: **높음**. 학교의 소액 용역(교육 프로그램, 영상 제작)은 주로 이쪽으로 나온다. 다만 HTML만 있으므로 자동 수집 대상에 넣을지는 별도로 판단해야 한다.
- 지방자치단체용 "지방계약플랫폼 S2B"(`/L2BNCustomer/L2B/`)가 따로 있다. 같은 현황 페이지가 있는지는 [미확인].

## E. 과학기술정보통신부 사업공고

- 공식: https://www.data.go.kr/data/15074634/openapi.do
- 엔드포인트: `https://apis.data.go.kr/1721000/msitannouncementinfo/businessAnnouncMentList`
- 승인은 개발·운영 모두 자동승인. 트래픽은 개발계정 10,000건. 형식은 XML(기본), `returnType=json`도 가능. 수정 2025-07-31
- 요청은 `ServiceKey`, `pageNo`, `numOfRows`, `returnType`뿐이다. **날짜 필터가 없다.**
- 응답: `subject`, `viewUrl`, `deptName`, `managerName`, `managerTel`, `pressDt`(게시일 `YYYY-MM-DD`), `fileName`, `fileUrl`. **마감일 필드가 없다.**
- 관련도: **중간**. NIPA·NIA가 수행하는 과기정통부 사업 공고(SW, AI, 디지털 교육)가 부처 명의로 올라온다. 다만 R&D 공고 비중이 크다.
- 겹침: 기업마당의 소관부처가 "과학기술정보통신부"인 공고와 겹칠 것으로 보인다 **[미확인]**.

## F. 중소벤처기업부 사업공고

- 공식: https://www.data.go.kr/data/15113297/openapi.do
- Base: `https://apis.data.go.kr/1421000/mssBizService_v2`, 오퍼레이션 `/getbizList_v2`
- 승인: 개발 자동승인, **운영 심의승인**. 트래픽: **개발계정 100건**. 형식: XML
- 요청: `serviceKey`, `pageNo`, `numOfRows`, `startDate`·`endDate`(공고등록일, `YYYY-MM-DD` 형식)
- 응답: `itemId`, `title`, `viewUrl`, `applicationStartDate`, `applicationEndDate`, `writerName`, `writerPosition`, `writerPhone`, `writerEmail`, `dataContents`, `fileName`, `fileUrl`
- 관련도: 낮음~중간. 중기부 본부 게시판 공고다.
- 겹침: 중기부 공고는 기업마당에도 올라오므로 상당 부분 겹칠 것으로 보인다 **[미확인]**.

## G. 중소벤처기업부 공고목록정보

- 공식: https://www.data.go.kr/data/15106237/openapi.do
- API 유형이 **LINK**여서 실제 호출 주소는 기관 쪽에 있다. 상세 페이지에 엔드포인트가 나와 있지 않다 **[미확인]**. 참고문서 `OpenApi활용가이드(공고목록정보).hwp`가 있다.
- 승인: 개발 자동승인, 운영 심의승인. 트래픽: "기관 정책에 따라 상이". 형식: JSON
- 내용: "중기부 산하 및 유관기관으로부터 수집한 공고정보". 공고명, 기간, 지원기관, 신청상태, 첨부파일을 준다.
- 관련도: 낮음. 기업마당과 같은 범위로 보인다 **[미확인]**.

## H. 한국지역정보개발원 입찰정보 조회 (지방공기업 클린아이)

- 공식: https://www.data.go.kr/data/15061206/openapi.do
- Base: `https://apis.data.go.kr/B551982/openApiBiddingInfo3`, 오퍼레이션 `/openXmlBiddingInfo2`
- 요청: `ac_year`, `from_month`, `to_month`, **`sidoCd`**(시도. 강원 코드값은 [미확인]), `type`
- 응답: `AC_YEAR`, `SIDO_NAME`, `ENT_NAME`, `TITLE`, `CONTENT`, `FILENAME1~3`, `LINK`, `REG_DATE`
- 승인: 개발 자동승인, 운영 심의승인. 트래픽: 개발계정 10,000건. 형식: XML
- 관련도: 낮음~중간. 강원 지방공기업(개발공사, 시군 공단 등)의 입찰 "공시"다. 금액이나 마감일 필드가 없다.
- 겹침: 같은 입찰이 나라장터에도 올라오는지 [미확인].

## I. 강원테크노파크

- 누리집: https://www.gwtp.or.kr/gwtp/index.php
  - 모집공고: `bbsNew_list.php?code=sub01b&keyvalue=sub01`
  - 계약공고: `bbsNew_list.php?code=sub01c&keyvalue=sub01`
- API/RSS: **찾지 못함.** HTML만 있다.
- 관련도: **중상**. 조사 시점의 모집공고에 "강원 지역주도 AI 대전환 수요기업 모집", "합성데이터 생성·활용 실무 교육", "강원 ICT 중소기업 정보보호 지원사업"이 있었다.
- 겹침: 기업마당의 진행 중인 강원 공고 59건 중 수행기관이 강원테크노파크인 것은 1건이었다. 같은 시점에 강원TP 게시판에는 "모집중"인 글이 4건 이상 있었다. 따라서 **기업마당에는 일부만 올라온다** (확인). 다만 국비사업은 소관 부처 이름으로 기업마당에 올라올 수 있다.

## J. 강원정보문화산업진흥원 (GICA)

- 누리집: https://www.gica.or.kr/Home/index
  - 공지사항: `/Home/H40000/H40100/boardList`
  - 입찰공고: `/Home/H40000/H40200/boardList`
- API/RSS: **찾지 못함.** HTML만 있다.
- 관련도: **높음**. 춘천에 있는 ICT·콘텐츠 진흥기관이다. 조사 시점의 입찰공고 게시판에 "AI융합경진대회사업 바이브코딩 앱 제작 교육", "지역 자율형 디지털 혁신 프로젝트", "XR&Metaverse Fair 참가지원" 같은 용역의 제안서 평가 결과와 구매규격 사전공개가 있었다.
- 겹침:
  - 입찰: 메뉴의 "개찰공고" 링크가 나라장터 기관코드 `instCd=B554784`로 이어진다. 따라서 GICA 입찰은 나라장터를 거친다. 나라장터 응답의 `ntceInsttCd`/`dminsttCd` 값이 이 코드와 같은지는 [미확인]. 같다면 **나라장터 수집분에서 GICA 건을 바로 표시할 수 있다**.
  - 지원사업: 기업마당의 진행 중인 강원 공고 59건 중 GICA 수행 건은 0건이었다. 공지사항의 모집 글은 기업마당에 없을 가능성이 있다 **[미확인]**.

## K. 강원특별자치도경제진흥원 (GWEP)

- 누리집: https://www.gwep.or.kr. 사업공고 게시판은 `/bbs/board.php?bo_table=gw_sub21`
- RSS: 그누보드 RSS 주소(`/bbs/rss.php?bo_table=gw_sub21`)를 호출하면 **"RSS 보기가 금지되어 있습니다."**가 돌아온다 (확인). API는 없다.
- 겹침: **기업마당에 많이 올라온다** (확인). 진행 중인 강원 공고 59건 중 수행기관이 강원특별자치도경제진흥원인 것이 다수였다(창업활성화, 해외물류비, 지식재산 분쟁, 청년창업자금 등).
- 관련도: 중간. 따로 수집할 필요는 낮다.

## L. 강원창조경제혁신센터

- 누리집: https://ccei.creativekorea.or.kr/gangwon/ (공지 목록은 스크립트로 불러온다)
- API/RSS: 찾지 못함 **[미확인]**.
- 관련도: 중간 (창업·오픈이노베이션 프로그램).
- 겹침: K-Startup에 올라오는지 [미확인].

## M. 강원특별자치도교육청

- 누리집: https://www.gwe.go.kr. "계약공개"(`/open/bbs/list.do?...`)와 "수의계약공개" 메뉴가 있다. HTML만 있다.
- data.go.kr: `강원특별자치도교육청교육과학정보원_기관 입찰공고 게시물 정보` (https://www.data.go.kr/data/15146858/fileData.do)
  - 교육지원청 입찰공고 게시물의 제목, 게시일, 조회수, 첨부 유무만 있다. 2025년분 564행이다. CSV이고 자동 변환 오픈API(XML/JSON)도 있다.
  - **업데이트 주기가 "연간"**(차기 등록 2027-08-21)이라 새 공고 수집용으로는 쓸 수 없다.
- 관련도: 공고 수요는 높지만 쓸 수 있는 데이터가 없다. 교육청 입찰은 나라장터(A)로, 학교 소액 견적은 S2B(D)로 간다.

## N. 춘천·원주·강릉 시청

- 춘천: 고시/공고 `https://www.chuncheon.go.kr/cityhall/administrative-info/notice-info/notice-announcement/`. 계약정보공개시스템은 `https://www.chuncheon.go.kr/contract/`. RSS 링크는 찾지 못했다.
- 원주: 고시·공고 `https://www.wonju.go.kr/www/selectBbsNttList.do?bbsNo=140&key=216`. RSS 링크는 찾지 못했다 (메인의 RSS 표시는 네이버 블로그 링크다).
- 강릉: 고시공고 게시판 주소를 확인하지 못했다 **[미확인]**.
- 겹침: 시군 지원사업은 기업마당에 `[강원] 춘천시 …`, `[강원] 원주시 …` 형태로 올라온다 (확인). 시 발주 입찰은 나라장터에 올라오는 것이 일반적이지만, 이번에 확인하지는 않았다 [미확인].
- 관련도: 낮음.

## O. 교육·SW 전국 기관

| 기관 | 확인한 것 | API/RSS | 관련도 |
|---|---|---|---|
| NIPA 정보통신산업진흥원 | data.go.kr `정보통신산업진흥원_글로벌ICT포털_공지사항` (https://www.data.go.kr/data/15132931/openapi.do): `apis.data.go.kr/B552551/noticeList/getNoticeList`, 자동승인, 개발계정 1,000건, JSON, 필드는 `title`·`detailLink`·`regdateStr`. **공공누리 4유형(상업적 이용 금지)** 이다. 해외진출 공지 위주라 본 사업공고가 아니다 | NIPA 본 사업공고 API는 찾지 못함 | 낮음 (API), 중간 (기관) |
| NIA 한국지능정보사회진흥원 | 누리집에 입찰공고(`/site/nia_kor/ex/bbs/List.do?cbIdx=78336`)와 수의계약 현황 게시판이 있다 | API/RSS 찾지 못함 | 중간 |
| KERIS 한국교육학술정보원 | 누리집에 입찰공고(`/main/tender/view/selectTenderList.do?mi=1076`), 계약체결, 수의계약현황 게시판이 있다. data.go.kr의 KERIS API는 학술·학교 정보뿐이다 | 공고 API 찾지 못함 | 중간 |
| 교육부 | data.go.kr에서 공모·공지 API를 찾지 못했다 (NEIS·커리어넷 API만 있음) | 찾지 못함 | 중간 |
| 한국과학창의재단 | `사업관리공고정보` (15155624): CSV, **1회성**, 93행이라 수집용이 아니다. `창의체험정보` (3052505): LINK형, 학생 체험 프로그램 정보라 공고가 아니다 | 공고 API 없음 | 낮음 |
| 소상공인시장진흥공단 | data.go.kr에는 상가정보 API만 있다. 지원사업 공고 API는 찾지 못했다 | 찾지 못함 | 낮음 |

이 기관들의 입찰은 나라장터로 나올 가능성이 높다. 그렇다면 A의 기관명 필터(`ntceInsttNm`)로 표시하면 된다. 다만 기관별로 확인하지는 않았다 [미확인]. 국비 지원사업은 기업마당이나 과기정통부 사업공고(E)에 일부 올라온다 [미확인].

## 참고: 검토했지만 제외한 것

- **전국입찰공고표준데이터** (data.go.kr 15023678, 조달청 공공데이터개방표준서비스): 설명이 "나라장터 입찰, 낙찰, 계약정보 데이터"다. 기존 나라장터 API와 원천이 같으므로 제외한다. 승인은 자동, 트래픽은 개발계정 10,000건.
- **(주)강원랜드 전자입찰 공고 등록 현황** (15136823): 1회성 파일이다.
- **재정경제부 공공기관 입찰정보** (3034231): HWP 파일 1개다.

---

## 추천 순위 (먼저 추가할 것부터)

1. **나라장터 강원·소액 필터 (A)**: 새 출처가 아니라 기존 API를 더 잘 쓰는 방법이다. 키를 새로 받을 필요가 없고 효과가 가장 크다. `PPSSrch02`에 `prtcptLmtRgnCd=51`과 `42`, 추정가격 상한, 업종을 넣고, `cntrctCnclsMthdNm`·`sucsfbidMthdNm`(소액수의)·`PrtcptPsblRgn02`로 순위를 매긴다. GICA·NIA·KERIS·교육청처럼 관심 있는 기관은 기관명으로 표시한다.
2. **나라장터 사전규격 (B)**: 같은 data.go.kr 키를 쓰고 자동승인이다. `swBizObjYn`과 기관명 필터가 있고, 입찰공고와 `bfSpecRgstNo`로 연결할 수 있다.
3. **강원도청 공고/고시 RSS (C)**: 키가 필요 없고 바로 동작하는 것을 확인했다. 관련 없는 글이 많으므로 제목 키워드 필터가 필요하다.
4. **과기정통부 사업공고 (E)**: 자동승인이고 하루 10,000건이다. 마감일과 날짜 필터가 없어서 신규 여부는 ID로 판단해야 한다. 기업마당과 얼마나 겹치는지 먼저 확인한 뒤 넣는다.
5. 보류: 중기부 사업공고 (F)와 공고목록정보 (G)는 기업마당과 겹칠 것으로 보이고 운영 단계가 심의승인이다. 클린아이 입찰정보 (H)는 금액·마감 필드가 없다.
6. **API가 없어 자동 수집이 불가한 것** (관련도는 높음): 학교장터 견적요청/소액수의공고 현황 (D), GICA 공지·입찰 (J), 강원테크노파크 모집공고 (I). 이 셋은 관련도가 높지만 HTML만 있다. 수집 대상에 넣을지는 별도로 결정해야 한다. 기관에 RSS나 API를 제공하는지 문의해 볼 수 있다.
7. 따로 넣을 필요 없음: 강원경제진흥원 (K)과 시군 지원사업 (N)은 기업마당에 이미 많이 올라온다. 기업마당 API의 `hashtags`(지역)로 "강원"을 거르는 것으로 충분해 보인다. 다만 기업마당 요청 파라미터는 `sources.md` 기준으로 아직 [미확인]이다.
