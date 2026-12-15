package kr.aicoschool.bid.collect.g2b;

import kr.aicoschool.bid.collect.ApiException;
import kr.aicoschool.bid.collect.CollectWindow;
import kr.aicoschool.bid.config.BidProperties;
import kr.aicoschool.bid.notice.NoticeDraft;
import kr.aicoschool.bid.notice.Source;
import kr.aicoschool.bid.notice.Tags;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class G2bCollectorTest {

    private final JsonMapper json = JsonMapper.builder().build();
    private final G2bCollector collector = new G2bCollector(RestClient.create(), json,
            new BidProperties(ZoneId.of("Asia/Seoul"), new BidProperties.Collect("", 7, 60),
                    new BidProperties.Keys("ab+cd/ef==", "", "")));

    // 명세(docs/sources.md 1번)의 필드 이름으로 만든 예시. 실제 응답은 키를 받은 뒤 확인
    private static final String OK = """
            {"response":{"header":{"resultCode":"00","resultMsg":"정상"},
             "body":{"items":[{"bidNtceNo":"R26BK00000001","bidNtceOrd":"000","bidNtceNm":"2026 AI 디지털 교육 운영 용역",
               "ntceInsttNm":"강원특별자치도교육청","dminsttNm":"○○중학교","ntceKindNm":"등록공고",
               "bidNtceDt":"2026-12-14 09:00:00","bidClseDt":"2026-12-24 10:00:00",
               "bidNtceDtlUrl":"https://www.g2b.go.kr/link?no=R26BK00000001","presmptPrce":"18000000"}],
              "numOfRows":100,"pageNo":1,"totalCount":1}}}
            """;

    @Test
    void 키의_특수문자를_모두_인코딩한다() {
        var w = new CollectWindow(Instant.parse("2026-12-14T00:00:00Z"), Instant.parse("2026-12-14T06:00:00Z"));
        String uri = collector.uri("getBidPblancListInfoServc02", w, 1).toString();
        assertThat(uri).contains("serviceKey=ab%2Bcd%2Fef%3D%3D");
        assertThat(uri).contains("inqryBgnDt=202612140900").contains("inqryEndDt=202612141500"); // 서울 시각
    }

    @Test
    void 정상_응답을_공고로() {
        JsonNode res = collector.parseResponse(OK);
        JsonNode item = res.path("body").path("items").get(0);
        NoticeDraft d = collector.toDraft(item, "용역");
        assertThat(d.sourceKey()).isEqualTo("R26BK00000001");
        assertThat(d.title()).isEqualTo("2026 AI 디지털 교육 운영 용역");
        assertThat(d.kind()).isEqualTo("용역 · 등록공고");
        assertThat(d.amount()).isEqualTo(18_000_000L);
        assertThat(d.deadlineAt()).isEqualTo(Instant.parse("2026-12-24T01:00:00Z"));
        assertThat(d.raw()).contains("R26BK00000001");
    }

    @Test
    void 키_오류는_재시도하지_않는_오류() {
        String xml = "<OpenAPI_ServiceResponse><cmmMsgHeader><errMsg>SERVICE ERROR</errMsg>"
                + "<returnAuthMsg>SERVICE_KEY_IS_NOT_REGISTERED_ERROR</returnAuthMsg><returnReasonCode>30</returnReasonCode>"
                + "</cmmMsgHeader></OpenAPI_ServiceResponse>";
        assertThatThrownBy(() -> collector.parseResponse(xml))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("30")
                .matches(e -> !((ApiException) e).retryable());
    }

    @Test
    void 서버_오류_코드는_재시도하는_오류() {
        String err = "{\"response\":{\"header\":{\"resultCode\":\"04\",\"resultMsg\":\"HTTP ERROR\"}}}";
        assertThatThrownBy(() -> collector.parseResponse(err))
                .isInstanceOf(ApiException.class)
                .matches(e -> ((ApiException) e).retryable());
    }

    @Test
    void 지역코드는_PPSSrch_에_참가제한지역코드로() {
        var w = new CollectWindow(Instant.parse("2026-12-14T00:00:00Z"), Instant.parse("2026-12-14T06:00:00Z"));
        String uri = collector.uri("getBidPblancListInfoServcPPSSrch02", w, 1, "51").toString();
        assertThat(uri).contains("/getBidPblancListInfoServcPPSSrch02?").contains("prtcptLmtRgnCd=51")
                .contains("serviceKey=ab%2Bcd%2Fef%3D%3D");
        assertThat(collector.uri("getBidPblancListInfoServc02", w, 1).toString()).doesNotContain("prtcptLmtRgnCd");
    }

    // 명세 기준 예시, 실제 응답 아님
    private static final String SMALL = """
            {"response":{"header":{"resultCode":"00","resultMsg":"정상"},
             "body":{"items":[{"bidNtceNo":"R26BK00000002","bidNtceOrd":"000","bidNtceNm":"학교 AI 캠프 운영 용역",
               "ntceInsttNm":"강원특별자치도교육청","ntceInsttCd":"B554784","cntrctCnclsMthdNm":"수의계약",
               "sucsfbidMthdNm":"소액수의견적(2인 이상 견적 제출)","bidNtceDt":"2026-12-14 10:00:00"}],
              "numOfRows":100,"pageNo":1,"totalCount":1}}}
            """;
    private static final String EMPTY = """
            {"response":{"header":{"resultCode":"00","resultMsg":"정상"},"body":{"items":"","numOfRows":100,"pageNo":1,"totalCount":0}}}
            """;

    // 면허제한·참가가능지역 응답 모양(2026-12-15 서버에서 실제로 받아 본 것과 같은 필드)
    private static final String LICENSES = """
            {"response":{"header":{"resultCode":"00","resultMsg":"정상"},"body":{"items":[
              {"bidNtceNo":"R26BK00000002","bidNtceOrd":"000","lmtGrpNo":"1","lmtSno":"1","lcnsLmtNm":"소프트웨어사업자/1468","bsnsDivNm":"용역"},
              {"bidNtceNo":"R26BK00000002","bidNtceOrd":"000","lmtGrpNo":"2","lmtSno":"2","lcnsLmtNm":"정보통신공사업/0036","bsnsDivNm":"용역"},
              {"bidNtceNo":"R26BK99999999","bidNtceOrd":"000","lmtGrpNo":"1","lmtSno":"1","lcnsLmtNm":"건축공사업/0001","bsnsDivNm":"용역"}],
              "numOfRows":100,"pageNo":1,"totalCount":3}}}
            """;
    private static final String REGIONS = """
            {"response":{"header":{"resultCode":"00","resultMsg":"정상"},"body":{"items":[
              {"bidNtceNo":"R26BK00000002","bidNtceOrd":"000","lmtSno":"1","prtcptPsblRgnNm":"강원특별자치도","bsnsDivNm":"용역"}],
              "numOfRows":100,"pageNo":1,"totalCount":1}}}
            """;

    @Test
    void 지역제한_조회에_나온_공고는_목록과_합쳐_강원제한_표시() {
        var builder = RestClient.builder();
        var server = MockRestServiceServer.bindTo(builder).ignoreExpectOrder(true).build();
        // 목록 4개: 용역만 한 건, 나머지 빈 응답
        server.expect(requestTo(containsString("/getBidPblancListInfoServc02?"))).andRespond(withSuccess(SMALL, MediaType.APPLICATION_JSON));
        server.expect(requestTo(containsString("/getBidPblancListInfoThng02?"))).andRespond(withSuccess(EMPTY, MediaType.APPLICATION_JSON));
        server.expect(requestTo(containsString("/getBidPblancListInfoFrgcpt02?"))).andRespond(withSuccess(EMPTY, MediaType.APPLICATION_JSON));
        server.expect(requestTo(containsString("/getBidPblancListInfoEtc02?"))).andRespond(withSuccess(EMPTY, MediaType.APPLICATION_JSON));
        // PPSSrch: 용역 51 에서 같은 공고, 나머지 빈 응답
        server.expect(requestTo(allOf(containsString("/getBidPblancListInfoServcPPSSrch02?"), containsString("prtcptLmtRgnCd=51"))))
                .andRespond(withSuccess(SMALL, MediaType.APPLICATION_JSON));
        server.expect(requestTo(allOf(containsString("/getBidPblancListInfoServcPPSSrch02?"), containsString("prtcptLmtRgnCd=42"))))
                .andRespond(withSuccess(EMPTY, MediaType.APPLICATION_JSON));
        server.expect(ExpectedCount.twice(), requestTo(containsString("/getBidPblancListInfoThngPPSSrch02?")))
                .andRespond(withSuccess(EMPTY, MediaType.APPLICATION_JSON));
        server.expect(requestTo(containsString("/getBidPblancListInfoLicenseLimit02?"))).andRespond(withSuccess(LICENSES, MediaType.APPLICATION_JSON));
        server.expect(requestTo(containsString("/getBidPblancListInfoPrtcptPsblRgn02?"))).andRespond(withSuccess(REGIONS, MediaType.APPLICATION_JSON));

        var c = new G2bCollector(builder.build(), json, new BidProperties(ZoneId.of("Asia/Seoul"),
                new BidProperties.Collect("", 7, 60), new BidProperties.Keys("k", "", "")));
        var drafts = c.fetch(new CollectWindow(Instant.parse("2026-12-14T00:00:00Z"), Instant.parse("2026-12-14T06:00:00Z")));

        server.verify();
        assertThat(drafts).hasSize(1);
        // 면허 제한(그룹 2개)·참가 가능 지역이 원본에 붙고, 지역은 목록 칸에도
        assertThat(drafts.getFirst().region()).isEqualTo("강원특별자치도");
        assertThat(drafts.getFirst().raw()).contains("\"_licenseLimits\"", "소프트웨어사업자/1468", "정보통신공사업/0036", "\"_regions\"")
                .doesNotContain("건축공사업");
        assertThat(drafts.getFirst().sourceKey()).isEqualTo("R26BK00000002");
        // 예시의 공고기관이 강원특별자치도교육청이라 강원교육도 붙는다
        assertThat(drafts.getFirst().tags()).containsExactly(Tags.SMALL_CONTRACT, Tags.GICA, Tags.GANGWON_EDU, Tags.GANGWON_ONLY);
    }

    @Test
    void 실제_응답_사본을_공고로() throws Exception {
        // 실제 응답(2026-12-14, 용역 목록 2건). 담당자 필드는 지운 사본
        String body;
        try (var in = getClass().getResourceAsStream("/g2b/servc-real.json")) {
            body = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
        JsonNode res = collector.parseResponse(body);
        var items = kr.aicoschool.bid.collect.Parse.items(res.path("body").path("items"));
        assertThat(items).hasSize(2);
        NoticeDraft d = collector.toDraft(items.getFirst(), "용역");
        assertThat(d.sourceKey()).isEqualTo("R26BK01900334");
        assertThat(d.title()).isEqualTo("2027년 진남체육공원 전기안전관리 상주 대행 용역");
        assertThat(d.organization()).isEqualTo("전남광주통합특별시 여수시");
        assertThat(d.amount()).isEqualTo(65_963_636L);
        assertThat(d.postedAt()).isEqualTo(Instant.parse("2026-12-13T03:40:37Z"));
        assertThat(d.deadlineAt()).isEqualTo(Instant.parse("2026-12-17T03:00:00Z"));
        assertThat(d.detailUrl()).startsWith("https://www.g2b.go.kr/link/PNPE027_01/");
        // 수의계약 + 소액수의견적, dsgntCmptYn=N, pq/tp 는 빈 문자열 → 소액수의만
        assertThat(d.tags()).containsExactly(Tags.SMALL_CONTRACT);
    }

    @Test
    void 합치기는_공고번호당_한_건_표시는_합집합() {
        var a = new NoticeDraft(Source.G2B, "A", "t", null, null, null, null, null, null, null, null, "{}", List.of(Tags.HARD));
        var b = new NoticeDraft(Source.G2B, "A", "t", null, null, null, null, null, null, null, null, "{}", List.of(Tags.GANGWON_ONLY));
        var c = new NoticeDraft(Source.G2B, "B", "u", null, null, null, null, null, null, null, null, "{}", List.of());
        var merged = G2bCollector.merge(List.of(a, c, b, b));
        assertThat(merged).extracting(NoticeDraft::sourceKey).containsExactly("A", "B");
        assertThat(merged.getFirst().tags()).containsExactlyInAnyOrder(Tags.HARD, Tags.GANGWON_ONLY);
    }

    @Test
    void 차수가_여럿이면_최신_차수만_남고_정정_표시() {
        // 12-14 실제 수집: 같은 공고가 등록공고(000)·변경공고(001)로 두 줄 떴다
        var first = draft("A", "2027년 식자재 납품 (원래)", "{\"bidNtceOrd\":\"000\"}", List.of(Tags.SMALL_CONTRACT));
        var second = draft("A", "2027년 식자재 납품 (변경)", "{\"bidNtceOrd\":\"001\"}", List.of(Tags.AMENDED));
        var merged = G2bCollector.merge(List.of(second, first));
        assertThat(merged).hasSize(1);
        assertThat(merged.getFirst().title()).endsWith("(변경)");
        assertThat(merged.getFirst().tags()).contains(Tags.SMALL_CONTRACT, Tags.AMENDED);
    }

    @Test
    void 최신_차수가_취소면_취소_표시가_남고_예전_차수의_취소는_안_남는다() {
        var canceled = draft("A", "t", "{\"bidNtceOrd\":\"001\"}", List.of(Tags.CANCELED));
        var origin = draft("A", "t", "{\"bidNtceOrd\":\"000\"}", List.of());
        assertThat(G2bCollector.merge(List.of(origin, canceled)).getFirst().tags()).contains(Tags.CANCELED);

        var oldCancel = draft("B", "t", "{\"bidNtceOrd\":\"000\"}", List.of(Tags.CANCELED));
        var reopened = draft("B", "t", "{\"bidNtceOrd\":\"001\"}", List.of());
        assertThat(G2bCollector.merge(List.of(oldCancel, reopened)).getFirst().tags())
                .doesNotContain(Tags.CANCELED).contains(Tags.AMENDED);
    }

    private static NoticeDraft draft(String key, String title, String raw, List<String> tags) {
        return new NoticeDraft(Source.G2B, key, title, null, null, null, null, null, null, null, null, raw, tags);
    }

    @Test
    void 구간은_6일을_넘지_않게_자른다() {
        assertThat(G2bCollector.MAX_SPAN).isEqualTo(java.time.Duration.ofDays(6));
        var w = new CollectWindow(Instant.parse("2026-11-01T00:00:00Z"), Instant.parse("2026-11-20T00:00:00Z"));
        var parts = w.split(G2bCollector.MAX_SPAN);
        assertThat(parts).hasSize(4);
        assertThat(parts).allSatisfy(p -> assertThat(java.time.Duration.between(p.from(), p.to()))
                .isLessThanOrEqualTo(java.time.Duration.ofDays(6)));
        assertThat(parts.getFirst().from()).isEqualTo(w.from());
        assertThat(parts.getLast().to()).isEqualTo(w.to());
    }

    @Test
    void JSON_으로_온_게이트웨이_키_오류도_재시도하지_않는다() {
        // 실제 응답(2026-12-14): HTTP 403 과 함께 이 JSON 이 온다
        String err = "{\"OpenAPI_ServiceResponse\":{\"cmmMsgHeader\":{\"errMsg\":\"SERVICE_KEY_IS_NOT_REGISTERED_ERROR\","
                + "\"returnAuthMsg\":\"등록되지 않은 서비스키\",\"returnReasonCode\":\"30\"}}}";
        assertThatThrownBy(() -> collector.parseResponse(err))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("30")
                .matches(e -> !((ApiException) e).retryable());
    }
}
