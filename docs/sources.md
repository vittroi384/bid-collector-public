# 수집 대상 6곳 Open API 조사

조사일: 2026-12-14
출처: 각 기관 공식 페이지, 공공데이터포털(data.go.kr) 상세 페이지에 실린 Swagger 명세, 포털 참고문서(활용가이드). 공식 페이지에서 확인하지 못한 내용에는 **[미확인]**을 붙였다.
라이브 여부: 인증키 없이 또는 잘못된 키로 엔드포인트를 호출해서 서버가 응답하는지만 확인했다. 실제 데이터 응답은 아직 확인하지 않았다(키 없음).

## 요약

| # | 출처 | API | 키 발급처 | 승인 | 상태 |
|---|---|---|---|---|---|
| 1 | 조달청 나라장터 입찰공고 | `apis.data.go.kr/1230000/ad/BidPublicInfoService02` | data.go.kr | 개발·운영 모두 자동승인 | 라이브 (옛 15000802 페이지는 404) |
| 2 | 기업마당 지원사업 | `www.bizinfo.go.kr/uss/rss/bizinfoApi.do` | 기업마당 "정책정보 개방" 사용 신청 | [미확인] | 엔드포인트는 응답함. 공식 명세 페이지는 현재 404 |
| 3 | 보조금24 (정부24 공공서비스) | `api.odcloud.kr/api/gov24/v3/serviceList` | data.go.kr | 개발·운영 모두 자동승인 | 라이브 |
| 4 | e나라도움 (국고보조 공모) | e나라도움 자체 API는 찾지 못함. 대안: 기획예산처 `apis.data.go.kr/1051000/MoefOpenAPI2025` | data.go.kr | 개발·운영 모두 자동승인 | 대안 API 라이브 |
| 5 | K-Startup 사업공고 | `apis.data.go.kr/B552735/kisedKstartupService02` | data.go.kr | 개발·운영 모두 자동승인 | 라이브 |
| 6 | KOCCA 지원사업 공고 | `kocca.kr/api/pims/List.do` | KOCCA 누리집(로그인 필요) | KOCCA 쪽 [미확인]. data.go.kr 등록 정보는 개발 자동승인, 운영 심의승인 | 라이브 |

data.go.kr 공통 사항:
- 트래픽은 "개발계정" 기준이고 운영계정은 활용사례를 등록하면 늘릴 수 있다고 적혀 있다. 조달청 가이드에 따르면 이 한도는 **상세기능(오퍼레이션)별 일일 트래픽**이다.
- 일일 한도를 넘기면 오류코드 22, 등록되지 않은 키는 30, 기간이 끝난 키는 31이 돌아온다.
- `apis.data.go.kr` 게이트웨이에서는 오류가 나면 `OpenAPI_ServiceResponse.cmmMsgHeader` XML/JSON이 돌아오고, `api.odcloud.kr`에서는 `{"code":-4,"msg":"등록되지 않은 인증키 입니다."}` 형식이 돌아오는 것을 확인했다.

---

## 1. 조달청 나라장터 입찰공고정보서비스

- 공식 페이지: https://www.data.go.kr/data/15129394/openapi.do
- 제공: 조달청 조달데이터관리팀
- 등록일 2024-07-02, 수정일 2026-11-10, 업데이트 주기는 실시간
- 키: data.go.kr 활용신청을 거쳐 발급받는 `serviceKey`
- 승인: 개발단계·운영단계 모두 자동승인
- 트래픽: 개발계정 **1,000건**(오퍼레이션별·일 단위). 참고문서 기준 초당 최대 30 tps, 평균 응답 500ms.
- 형식: XML이 기본값이고, `type=json`을 주면 JSON으로 받는다.
- 참고문서: `조달청_OpenAPI참고자료_나라장터_입찰공고정보서비스_1.3_261110.docx`(상세 페이지에서 받을 수 있음)
- 상태: **라이브**. 옛 서비스 페이지(data.go.kr 15000802, `BidPublicInfoService04`)는 404로 내려가 있다. 현재 주소에는 `/ad/` 경로와 `02` 접미사가 붙는다.

**중요 변경 (2026-11-10 공지):** 모든 오퍼레이션에서 조회기간 한도가 **1개월에서 7일로** 줄었다.

### 엔드포인트
Base: `https://apis.data.go.kr/1230000/ad/BidPublicInfoService02`

업무구분마다 오퍼레이션이 따로 있다. 업무구분과 맞지 않는 오퍼레이션을 쓰면 정상 응답이 오지 않는다고 명세에 적혀 있다.

| 용도 | 오퍼레이션 |
|---|---|
| 물품 목록 | `/getBidPblancListInfoThng02` |
| 용역 목록 | `/getBidPblancListInfoServc02` |
| 공사 목록 | `/getBidPblancListInfoCnstwk02` |
| 외자 목록 | `/getBidPblancListInfoFrgcpt02` |
| 기타공고 목록 | `/getBidPblancListInfoEtc02` |
| 검색조건 조회(물품/용역/공사/외자/기타) | `/getBidPblancListInfo{Thng,Servc,Cnstwk,Frgcpt,Etc}PPSSrch02` |
| 부가 정보 | 기초금액, 변경이력, 면허제한, 참가가능지역, 첨부파일 등 (총 30개 경로) |

### 요청 파라미터 (목록 오퍼레이션: Thng/Servc/Cnstwk/Frgcpt)
| 파라미터 | 필수 | 설명 |
|---|---|---|
| `serviceKey` | 필수 | 인증키 |
| `pageNo` | 필수 | 페이지 번호 |
| `numOfRows` | 필수 | 한 페이지 결과 수. 최대값은 문서에 적혀 있지 않다 **[미확인]**(항목 크기 4자리) |
| `type` | 선택 | `json` |
| `inqryDiv` | 필수 | 1: 등록일시, 2: 입찰공고번호, 3: 변경일시 (참고문서 기준) |
| `inqryBgnDt` / `inqryEndDt` | 1·3일 때 필수 | `YYYYMMDDHHMM` (예: `202507010000` ~ `202507012359`), 간격 최대 7일 |
| `bidNtceNo` | 2일 때 필수 | 입찰공고번호 |

PPSSrch(검색조건) 오퍼레이션에서 추가로 쓸 수 있는 파라미터: `bidNtceNm`, `ntceInsttCd`, `ntceInsttNm`, `dminsttCd`, `dminsttNm`, `refNo`, `prtcptLmtRgnCd`, `prtcptLmtRgnNm`, `indstrytyCd`, `indstrytyNm`, `presmptPrceBgn`, `presmptPrceEnd`, `prcrmntReqNo`, `bidClseExcpYn`, `intrntnlDivCd`, `dtilPrdctClsfcNo`.
- PPSSrch의 `inqryDiv` 설명은 "1:공고게시일시 2:입찰공고번호"다.

### 응답 구조
`response.header.{resultCode, resultMsg}`, `response.body.{items.item[], numOfRows, pageNo, totalCount}`
정상일 때 `resultCode`는 `00`이다.

| 필요 항목 | 필드 | 비고 |
|---|---|---|
| 공고 ID | `bidNtceNo` + `bidNtceOrd`(차수) | 차수가 다르면 같은 공고번호라도 다른 건으로 다뤄야 함 |
| 제목 | `bidNtceNm` | |
| 기관 | `ntceInsttNm`(공고기관), `dminsttNm`(수요기관), 코드 `ntceInsttCd`·`dminsttCd` | |
| 게시일 | `bidNtceDt`(입찰공고일시), `rgstDt`(등록일시), `chgDt`(변경일시. 기타공고에는 없음) | |
| 마감일 | `bidClseDt`(입찰마감일시), `opengDt`(개찰일시) | |
| 상세 URL | `bidNtceDtlUrl`(입찰공고상세URL), `bidNtceUrl` | |
| 금액 | `presmptPrce`(추정가격), `asignBdgtAmt`(배정예산금액: 물품·용역·외자), `bdgtAmt`(예산금액: 공사), `VAT` | |
| 지역·분류 | 공사: `cnstrtsiteRgnNm`(공사현장지역명). 용역: `srvceDivNm`, `pubPrcrmntClsfcNm`. 공통: `ntceKindNm`(공고종류명). 참가가능지역은 별도 오퍼레이션 `getBidPblancListInfoPrtcptPsblRgn02` | |

- 응답 일시 형식: `YYYY-MM-DD HH:MM:SS` (예 `2025-07-01 06:23:47`)
- 페이징: `totalCount`를 보고 `pageNo`를 늘려 가며 받는다.

### 설계 영향
- 6시간 주기로 `inqryDiv=1`과 직전 수집 시각부터 현재까지의 구간으로 호출하면 7일 한도 안에 들어간다. 다만 첫 적재(백필)는 7일씩 잘라서 받아야 한다.
- 물품·용역·공사·외자(필요하면 기타까지) 4~5개 오퍼레이션을 각각 호출해야 한다. 한도는 오퍼레이션마다 1,000건/일이다.
- 정정공고까지 잡으려면 `inqryDiv=3`(변경일시) 호출도 함께 해야 한다.

---

## 2. 기업마당 지원사업정보 API

- 공식 페이지: https://www.bizinfo.go.kr/apiList.do (활용정보 > 정책정보 개방)
- 운영: 중소벤처기업부 기업마당 (시스템 문의 02-867-9765, 중소벤처기업연구원)
- 목록 페이지에 적힌 정보: "지원사업정보 API: 기관별, 분야별 최신 지원사업 공고 정보 제공", REST, JSON/XML, 등록일 2023.08.02, 수정일 2025.11.14. 같은 곳에 "행사정보 API"도 있다.
- 목록 페이지 원문: **"정책정보 개방은 마감되지 않은 공고에 한하여 제공됩니다."**
- 키: 기업마당 "정책정보 개방" 사용 신청에서 발급받는다. FAQ에 따르면 신청할 때 기관(기업)명, 신청자명, 이메일, 전화번호, 시스템명, 시스템 IP, 시스템 URL이 필수다. 개발 전이라면 시스템명은 가칭, IP는 현재 IP, URL은 `https://localhost`로 입력하라고 안내한다.
- 승인 방식(자동/수동): **[미확인]**
- 트래픽 한도: **[미확인]**
- 상태: 엔드포인트 `https://www.bizinfo.go.kr/uss/rss/bizinfoApi.do`는 키 없이 호출하면 `<reqErr>인증키를 입력해주세요.</reqErr>`가 담긴 RSS XML을 돌려준다. 서버는 살아 있다. 다만 **공식 상세 명세 페이지 `/apiDetail.do?id=bizinfoApi`는 조사 시점에 404**여서 요청·응답 명세를 공식 문서로 확인하지 못했다.

### 요청·응답 (모두 [미확인])
아래 내용은 공식 문서가 아니라 공개 GitHub 코드(`kwanGDss/mcp-bizinfo`의 `lib/bizinfo.js`)에서 읽은 것이다. 키를 받은 뒤 실제 응답으로 반드시 검증해야 한다.
- 요청: `crtfcKey`(인증키), `dataType=json`, `pageIndex`, `pageUnit`, `hashtags`(지역 등 해시태그)
- 응답 JSON: 최상위 `jsonArray`
- 항목: `pblancId`(공고 ID), `pblancNm`(제목), `jrsdInsttNm`(소관기관), `excInsttNm`(수행기관), `creatPnttm`(등록일), `reqstBeginEndDe`(신청기간. 시작~끝이 한 문자열로 들어 있는 것으로 보임), `pblancUrl`(상세 URL. 상대경로일 수 있음), `pldirSportRealmLclasCodeNm`(지원분야 대분류), `hashTags`, `trgetNm`(대상), `bsnsSumryCn`(요약)
- 같은 코드는 RSS 형식 필드(`title`, `link`, `seq`, `author`, `lcategory`, `pubDate`, `reqstDt`, `description`)도 대비해서 처리한다.
- 날짜 형식, 페이지 크기 상한, 마감일만 따로 담는 필드: **[미확인]**

### 설계 영향
- 마감되지 않은 공고만 내려오므로 "이미 마감된 공고"를 API로 다시 조회할 수는 없다. 상태 관리는 우리 DB에서 해야 한다.
- 신청기간이 "시작~끝" 문자열 하나로 오는 것으로 보여서 파싱이 필요할 수 있다 [미확인].

---

## 3. 보조금24: 행정안전부 대한민국 공공서비스(혜택) 정보

- 공식 페이지: https://www.data.go.kr/data/15113968/openapi.do
- 제공: 행정안전부. 수정일 2025-12-29, 업데이트 주기는 실시간
- 키: data.go.kr `serviceKey`. 쿼리 파라미터 `serviceKey`나 헤더 `Authorization`(Swagger의 securityDefinitions) 중 하나로 보낸다.
- 승인: 개발·운영 모두 자동승인
- 트래픽: 개발계정 **10,000건**(일 단위)
- 형식: JSON이 기본값이고, `returnType=XML`을 주면 XML로 받는다.
- 상태: **라이브** (`api.odcloud.kr`이 키 오류 응답을 돌려줌)

### 엔드포인트
Base: `https://api.odcloud.kr/api` (Swagger: `https://infuser.odcloud.kr/api/stages/44436/api-docs`)
- `/gov24/v3/serviceList`: 공공서비스 목록
- `/gov24/v3/serviceDetail`: 상세
- `/gov24/v3/supportConditions`: 지원조건

### 요청 파라미터 (serviceList)
- `page`(기본 1), `perPage`(기본 10), `returnType`
- 필터(odcloud `cond[...]` 문법):
  - `cond[서비스ID::EQ]`, `cond[서비스명::LIKE]`
  - `cond[등록일시::GT|GTE|LT|LTE]`, `cond[수정일시::GT|GTE|LT|LTE]`
  - 포털 상세 페이지에는 `cond[소관기관유형::LIKE]`, `cond[사용자구분::LIKE]`도 있다. Swagger 파일(2023년 판)과 내용이 조금 다르다.
- `perPage` 상한: **[미확인]**
- `cond[등록일시]`·`cond[수정일시]` 값의 형식: **[미확인]**

### 응답
`{page, perPage, totalCount, currentCount, matchCount, data:[...]}`. 필드명이 **한글**이다.

| 필요 항목 | 필드 |
|---|---|
| ID | `서비스ID` |
| 제목 | `서비스명` |
| 기관 | `소관기관명`, `소관기관코드`, `소관기관유형`, `부서명`, `접수기관` |
| 게시일 | `등록일시`, `수정일시` |
| 마감 | `신청기한`(자유 텍스트로 보임 [미확인]), `신청기한유형`(Swagger에만 있음) |
| 상세 URL | `상세조회URL` |
| 금액 | 별도 숫자 필드 없음. 내용은 `지원내용` 텍스트에 들어 있음 |
| 분류 | `서비스분야`, `지원유형`, `사용자구분`, `지원대상`, `선정기준` |
| 기타 | `서비스목적요약`, `신청방법`, `전화문의`, `조회수` |

### 설계 영향
- 이 데이터는 공모·입찰 "공고"가 아니라 상시 운영되는 **공공서비스(혜택) 목록**이다. 마감일이 날짜 필드로 오지 않는다. 증분 수집은 `cond[수정일시::GTE]`로 하는 것이 맞아 보인다.
- 필드명이 한글이라 Java DTO에 `@JsonProperty("서비스ID")`처럼 매핑해야 한다.

---

## 4. e나라도움 (국고보조금 공모)

- e나라도움(www.gosims.go.kr)이 공모 목록을 내주는 **자체 Open API는 공식 페이지에서 찾지 못했다**(없다는 공지를 확인한 것은 아님 **[미확인]**). 확인할 곳은 e나라도움 상담센터 1670-9595.
- **대안 (data.go.kr, 공식): 기획예산처_국고보조금 공모사업 상세**
  - 공식 페이지: https://www.data.go.kr/data/15156853/openapi.do
  - 제공: 기획예산처 국고보조금총괄담당관. 등록 2025-12-24, 수정 2025-12-30, 업데이트 주기는 실시간
  - 이 데이터가 e나라도움 공모 게시판과 같은 원천인지는 페이지에 적혀 있지 않다 **[미확인]**.
  - 승인: 개발·운영 모두 자동승인. 트래픽: 개발계정 10,000건(일)
  - 상태: **라이브** (게이트웨이가 키 오류 코드 30을 돌려줌)
- 파일 데이터: 기획예산처_국고보조금_공모현황목록 (https://www.data.go.kr/data/15164636/fileData.do). CSV이고 갱신은 "수시(1회성)". 열은 사업연도, 공모번호, AS소관명, 부문명, 분야명, 공고명, 등록일시. 6시간 주기 수집에는 맞지 않는다.

### 대안 API 엔드포인트
Base: `https://apis.data.go.kr/1051000/MoefOpenAPI2025`
- `/T_OPD_ASBS_PBNS_UNITY`: 국고보조사업지원정보종합 (공고 정보 포함)
- `/T_OPD_ASBS_UNITY`: 국고보조사업구조정보

### 요청 파라미터 (T_OPD_ASBS_PBNS_UNITY)
| 파라미터 | 필수 | 설명 |
|---|---|---|
| `serviceKey`, `pageNo`, `numOfRows` | 필수 | |
| `resultType` | 필수 | `XML` / `JSON` |
| `bsnsyear` | 필수 | 사업연도 |
| `dtlbz_nm`, `ddtlbz_nm`, `jrsd_nm`, `pblanc_nm`, `dlvpl_nm` | 선택 | 내역사업명, 상세내역사업명, 소관명, 공고명, 수행기관명 |
| `ddtlbz_updt_dt`, `pblanc_updt_dt` | 선택 | 상세내역사업수정일시, 공고수정일시. 형식과 비교 방식(이상/일치) **[미확인]** |

### 응답
`header.{resultCode,resultMsg}`, `body.{numOfRows,pageNo,totalCount,items.item[]}`. 필드명은 대문자다.

| 필요 항목 | 필드 |
|---|---|
| ID | 전용 공고번호 필드는 없음. `DTLBZ_DDTLBZ_ID`(내역보조ID), `DDTLBZ_ID`, `DTLBZ_ID`가 있음. 공고 단위 고유키로 무엇을 써야 하는지 **[미확인]** |
| 제목 | `PBLANC_NM`(공고명), `DDTLBZ_NM`, `DTLBZ_NM` |
| 기관 | `JRSD_NM`(소관명), `DLVPL_NM`(수행기관명) |
| 게시일 | `PBLANC_BEGIN_DE`(공고시작일자), `PBLANC_UPDT_DT`(공고수정일시) |
| 마감일 | `PBLANC_END_DE`(공고종료일자), `RCEPT_BEGIN_DE`/`RCEPT_END_DE`(접수시작/종료일자), `RCEPT_PD_DC` |
| 상세 URL | `PBLANC_POPUP_URL`(공고팝업URL), `BSNS_GUIDANCE_URL`, `BSNS_POPUP_URL` |
| 금액 | `SPORT_BGAMT`(지원예산액), `TGYL_YEAR_BSNS_AMOUNT`(당해년도사업금액), `GOVSUBY`(국고보조금), `LOCGOV_ALOTM`, `SALM`, `ETC_ALOTM` |
| 지역·분류 | `CTPRVN_NM`, `SIGNGU_NM`, `LEGALDONG_EMD_NM`, `CMMN_ATRB_NM`, `CL_STDR_DC` |
| 기타 | `SPORT_TRGET_CN`, `SPORT_CN_DC`, `SLCTN_STDR_DC`, `REQST_RCEPT_MTH_CN`, `STDR_DE`(데이터 개방 기준일자) |

- 날짜 필드 형식: **[미확인]**

---

## 5. K-Startup: 창업진흥원 조회서비스

- 공식 페이지: https://www.data.go.kr/data/15125364/openapi.do
- 제공: 창업진흥원 디지털AI실. 등록 2023-12-05, 수정 2026-11-25
- 참고문서: 서비스설계서 v3.0 (zip, 상세 페이지에서 받을 수 있음)
- 키: data.go.kr `serviceKey`
- 승인: 개발·운영 모두 자동승인
- 트래픽: 개발계정 **10,000건**(일). 설계서 기준 30 tps, 평균 응답 500ms
- 형식: XML이 기본값이고, `returnType=json`을 주면 JSON으로 받는다.
- 상태: **라이브** (게이트웨이가 키 오류 코드 30을 돌려줌). 현재 버전은 `kisedKstartupService02`(`...02` 오퍼레이션)이다.

### 엔드포인트
Base: `https://apis.data.go.kr/B552735/kisedKstartupService02`
- `/getAnnouncementInformation02`: 지원사업 공고 정보 (수집 대상)
- `/getBusinessInformation02`: 통합공고 지원사업 정보
- `/getContentInformation02`, `/getStatisticalInformation02`: 콘텐츠·통계

### 요청 파라미터 (getAnnouncementInformation02)
- `serviceKey`, `page`, `perPage`, `returnType`. `perPage` 상한은 **[미확인]**
- 필터(odcloud 형식):
  - `cond[biz_pbanc_nm::LIKE]`, `cond[supt_biz_clsfc::LIKE]`, `cond[supt_regin::LIKE]`, `cond[intg_pbanc_yn::EQ]`, `cond[intg_pbanc_biz_nm::LIKE]`, `cond[aply_trgt_ctnt::LIKE]`, `cond[aply_trgt::LIKE]`, `cond[biz_enyy::LIKE]`, `cond[biz_trgt_age::LIKE]`, `cond[prfn_matr::LIKE]`
  - `cond[pbanc_rcpt_bgng_dt::GTE]`, `cond[pbanc_rcpt_end_dt::LTE]`: 형식 `yyyyMMdd`
  - `cond[rcrt_prgs_yn::EQ]`: 기본 Y. Y는 모집중, N은 모집마감

### 응답
`{currentCount, matchCount, page, perPage, totalCount, data:{item:[...]}}` (Swagger 기준)

| 필요 항목 | 필드 |
|---|---|
| ID | `pbanc_sn`(공고일련번호) |
| 제목 | `biz_pbanc_nm`, `intg_pbanc_biz_nm` |
| 기관 | `pbanc_ntrp_nm`(창업 지원 기관명), `sprv_inst`(주관 기관), `biz_prch_dprt_nm` |
| 게시일 | **등록일 필드가 없음** |
| 마감일 | `pbanc_rcpt_end_dt`(접수 종료), `pbanc_rcpt_bgng_dt`(접수 시작) |
| 상세 URL | `detl_pg_url` |
| 신청 URL | `biz_aply_url`, `biz_gdnc_url` |
| 금액 | 숫자 필드 없음 (`support_ctnt` 텍스트) |
| 지역·분류 | `supt_regin`, `supt_biz_clsfc`, `aply_trgt`, `biz_enyy`, `biz_trgt_age` |
| 상태 | `rcrt_prgs_yn` |

`detl_pg_url`·`biz_aply_url`의 뜻은 문서마다 다르다. 설계서 v3.0에는 `detl_pg_url`이 "상세페이지URL", `biz_aply_url`이 "사업 신청 URL"로 되어 있고, 포털 Swagger에는 반대로 적혀 있다. 설계서 예시값(`...bizpbanc-ongoing.do?schM=view&pbancSn=14212`)으로 보면 `detl_pg_url`이 상세 페이지다. 상세 URL은 `http(s)://` 없이 올 수 있다.

- 날짜 형식도 문서마다 다르다. 요청 조건은 `yyyyMMdd`인데, 설계서의 응답 예시는 `2012-11-29 00:00:00` 형식이다. 실제 응답으로 확인해야 한다 **[미확인]**.
- 게시일이 없으므로 "새 공고" 판단은 `pbanc_sn`이 처음 보이는지로 해야 한다.
- GitHub 비공식 문서(NomaDamas/k-skill)에 따르면 `supt_regin` 필터가 서버에서 적용되지 않는 사례가 있었다 **[미확인, 비공식]**.

---

## 6. KOCCA 한국콘텐츠진흥원 지원사업 공고

- 공식 페이지:
  - KOCCA OPEN API 안내: https://www.kocca.kr/kocca/subPage.do?menuNo=204795
  - 이용가이드(명세): https://www.kocca.kr/kocca/subPage.do?menuNo=204796
  - data.go.kr 등록: https://www.data.go.kr/data/15134251/openapi.do (API 유형 "LINK". 실제 호출은 KOCCA 서버로 간다. 등록 2024-08-28, 수정 2025-07-04)
- 제공: 한국콘텐츠진흥원 (data.go.kr 관리부서는 정보보안팀)
- 키: **KOCCA에서 발급받은 서비스키**. 이용가이드의 "활용신청"은 `/kocca/api/userOpenApiRegist.do?...apiId=204104&apiNm=지원사업`이고, 로그인 페이지로 넘어간다. 발급 키는 "API 키조회" 메뉴에서 확인한다.
- 승인: KOCCA 쪽 승인 방식은 **[미확인]**. data.go.kr 등록 정보에는 개발단계 자동승인, 운영단계 **심의승인**으로 되어 있다.
- 트래픽: data.go.kr에는 "해당 기관의 정책에 따라 상이"라고만 되어 있다 **[미확인]**.
- 형식: JSON
- 상태: **라이브**. 키 없이 호출하면 `ERROR-003 서비스키 미입력 오류`, 잘못된 키로 호출하면 `INFO-100 유효하지 않은 서비스키`가 돌아온다.

### 엔드포인트와 요청
`GET https://kocca.kr/api/pims/List.do`

| 파라미터 | 필수 | 설명 |
|---|---|---|
| `serviceKey` | 필수 | KOCCA 서비스키 |
| `cate` | 선택 | 1 자유공모, 2 지정공모, 3 모집공고, 4 종료된 사업 |
| `startDt` / `endDt` | 선택 | 조회 시작/종료일 `YYYYMMDD` |
| `pageNo` | 선택 | 기본 1 |
| `numOfRows` | 선택 | 기본 10, **최대 100** |

명세표에는 `startDt`/`endDt`가 있는데, 샘플 URL에는 `viewStartDt`/`viewEndDt`가 쓰였다. 어느 쪽이 맞는지 **[미확인]**이다. 조회 기준이 등록일인지도 [미확인]이다.

같은 형식의 관련 API:
- `/api/finance/List.do`: 금융지원. cate는 a1 투자, a2 융자, a3 금융연계
- `/api/tender/List.do`: 입찰공고. cate는 01 입찰, 02 재입찰, 03 종료. 응답에 `tenderLink`(나라장터 링크)가 있다.

### 응답
`{"INFO": {resultCode, resultMgs, title, boardTitle, cate, pageNo, numOfRows, listCount, list:[...]}}`

| 필요 항목 | 필드 |
|---|---|
| ID | `intcNoSeq`(사업번호, 예 `3-22-J261-006`) |
| 제목 | `title` |
| 기관 | 없음 (KOCCA 단일 기관) |
| 게시일 | 명세표는 `regDate`, 지원사업 샘플은 `regDt`(`YYYYMMDD`) |
| 마감일 | `endDt`(접수마감일), `startDt`(접수시작일). 지원사업 샘플은 `YYYYMMDD`, 입찰 샘플은 epoch 밀리초(`1646924400000`) |
| 상세 URL | `link`. 샘플은 `www.kocca.kr/kocca/pims/view.do?intcNo=...` 형태로 스킴이 없다 |
| 금액 | 없음 |
| 분류 | 명세표는 `cata`(분류), 샘플은 `cate`(예 "모집공고") |
| 기타 | `hit`, `content`(본문) |

- 결과코드: `INFO-000` 정상, `INFO-200` 검색 결과 없음, `INFO-100` 잘못된 키, `ERROR-001`/`002`/`003` 파라미터 오류
- 공식 명세 안에서도 필드명이 엇갈린다: `resultMsg`/`resultMgs`, `regDate`/`regDt`, `cata`/`cate`, `startDt`/`viewStartDt`, 그리고 날짜 형식. 실제 응답을 받아 본 뒤 DTO를 확정해야 한다.
- 페이징: `listCount`가 전체 건수인지, 현재 페이지 건수인지 **[미확인]**이다.

---

## 계획에 영향 주는 사항

1. **나라장터 조회기간 7일 제한** (2026-11-10부터). 6시간 증분 수집에는 문제없다. 백필은 7일씩 나눠 받아야 한다. 개발계정 한도가 오퍼레이션별 1,000건/일로 적으므로, 운영 전에 활용사례를 등록하고 트래픽 증가를 신청해야 한다.
2. **기업마당 공식 명세 페이지가 404**이고 승인 방식도 공식 문서로 확인하지 못했다. 필드명은 비공식 코드에서만 확인됐다. 키를 받은 뒤 실제 응답으로 검증하는 단계가 필요하다. 마감 전 공고만 제공된다.
3. **e나라도움에는 자체 공개 API를 찾지 못했다.** 기획예산처 국고보조금 공모사업 API(data.go.kr 15156853)로 대체할 수 있는지 판단해야 한다. 공고 고유 ID 필드가 명확하지 않다.
4. **보조금24는 "공고"가 아니라 상시 혜택 목록**이다. 마감일이 날짜 필드로 없고, 필드명이 한글이다.
5. **KOCCA 키는 data.go.kr 키가 아니라 KOCCA 누리집 회원가입·로그인 후 별도 신청**이다. 운영단계는 data.go.kr 기준으로 심의승인이다.
6. **K-Startup에는 게시일 필드가 없다.** 상세 URL 필드의 뜻이 문서마다 다르다.
7. 날짜 형식이 출처마다 다르다: `YYYYMMDDHHMM`(요청), `YYYY-MM-DD HH:MM:SS`, `yyyyMMdd`, epoch ms. 출처별 파서가 필요하다.
8. 키는 3종류다: data.go.kr 하나(1, 3, 4대안, 5에 공통, 활용신청은 각각), 기업마당 crtfcKey, KOCCA serviceKey. 키 파일은 저장소 밖에 둔다.
