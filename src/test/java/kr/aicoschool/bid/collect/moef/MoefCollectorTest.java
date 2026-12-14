package kr.aicoschool.bid.collect.moef;

import kr.aicoschool.bid.collect.ApiException;
import kr.aicoschool.bid.collect.CollectWindow;
import kr.aicoschool.bid.collect.Parse;
import kr.aicoschool.bid.config.BidProperties;
import kr.aicoschool.bid.notice.NoticeDraft;
import kr.aicoschool.bid.notice.Tags;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MoefCollectorTest {

    private final JsonMapper json = JsonMapper.builder().build();
    private final MoefCollector collector = new MoefCollector(RestClient.create(), json,
            new BidProperties(ZoneId.of("Asia/Seoul"), new BidProperties.Collect("", 7, 60),
                    new BidProperties.Keys("ab+cd/ef==", "", "")));

    private List<JsonNode> realRows() throws Exception {
        // 실제 응답(2026-12-14) 1행. 쓰는 필드만 남긴 사본(수행기관명·긴 글 지움). 값이 모두 CDATA 로 감싸여 있다
        try (var in = getClass().getResourceAsStream("/moef/list-real.json")) {
            String body = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            return Parse.items(collector.parseResponse(body).path("body").path("items"));
        }
    }

    @Test
    void 키를_인코딩하고_사업연도와_수정일을_넣는다() {
        String uri = collector.uri(2026, LocalDate.of(2026, 12, 8), 1).toString();
        assertThat(uri).contains("serviceKey=ab%2Bcd%2Fef%3D%3D").contains("bsnsyear=2026")
                .contains("pblanc_updt_dt=20261208").contains("resultType=JSON");
    }

    @Test
    void 구간의_날짜마다_부르고_일월_이월에는_작년도() {
        // 서울 날짜로 12-13 23:00 ~ 12-14 06:00 → 이틀
        var w = new CollectWindow(Instant.parse("2026-12-13T14:00:00Z"), Instant.parse("2026-12-13T21:00:00Z"));
        assertThat(collector.days(w)).containsExactly(LocalDate.of(2026, 12, 13), LocalDate.of(2026, 12, 14));
        assertThat(MoefCollector.years(LocalDate.of(2026, 12, 14))).containsExactly(2026);
        assertThat(MoefCollector.years(LocalDate.of(2027, 2, 28))).containsExactly(2027, 2026);
        assertThat(MoefCollector.years(LocalDate.of(2027, 3, 1))).containsExactly(2027);
    }

    @Test
    void 실제_응답_CDATA_를_벗겨_공고로() throws Exception {
        List<NoticeDraft> drafts = collector.toDrafts(realRows());
        assertThat(drafts).hasSize(1);
        NoticeDraft d = drafts.getFirst();
        assertThat(d.sourceKey()).isEqualTo("202600000570280400001B");
        assertThat(d.title()).isEqualTo("해외조달시장 진출 맞춤형 종합지원사업(상반기)");
        assertThat(d.organization()).isEqualTo("조달청");
        assertThat(d.postedAt()).isEqualTo(Instant.parse("2025-12-29T15:00:00Z"));
        assertThat(d.deadlineAt()).isEqualTo(Instant.parse("2026-02-06T14:59:59Z"));
        assertThat(d.detailUrl()).startsWith("https://www.bojo.go.kr/").doesNotContain("CDATA");
        assertThat(d.amount()).isEqualTo(1_800_000_000L);
        assertThat(d.tags()).isEmpty(); // 부산광역시
    }

    @Test
    void 같은_공고의_여러_행은_한_건_하나라도_강원이면_강원() {
        // 명세 기준 예시, 실제 응답 아님 (실제 응답 모양: CDATA 로 감싼 값)
        String rows = """
                [{"PBLANC_NM":"<![CDATA[지역 디지털 교육 지원]]>","JRSD_NM":"<![CDATA[과학기술정보통신부]]>","CTPRVN_NM":"<![CDATA[서울특별시]]>",
                  "PBLANC_POPUP_URL":"<![CDATA[https://www.bojo.go.kr/bojo.do?popShareUrl=/ia/x.do?&nttId=N1&pid=POPUP]]>"},
                 {"PBLANC_NM":"<![CDATA[지역 디지털 교육 지원]]>","JRSD_NM":"<![CDATA[과학기술정보통신부]]>","CTPRVN_NM":"<![CDATA[강원특별자치도]]>",
                  "PBLANC_POPUP_URL":"<![CDATA[https://www.bojo.go.kr/bojo.do?popShareUrl=/ia/x.do?&nttId=N1&pid=POPUP]]>"},
                 {"PBLANC_NM":"<![CDATA[]]>","CTPRVN_NM":"<![CDATA[강원특별자치도]]>"},
                 {"PBLANC_NM":"<![CDATA[주소 없는 공고]]>","JRSD_NM":"<![CDATA[중기부]]>","PBLANC_BEGIN_DE":"<![CDATA[20261201]]>"}]
                """;
        List<NoticeDraft> drafts = collector.toDrafts(Parse.items(json.readTree(rows)));
        assertThat(drafts).hasSize(2);
        assertThat(drafts.get(0).sourceKey()).isEqualTo("N1");
        assertThat(drafts.get(0).tags()).containsExactly(Tags.GANGWON);
        assertThat(drafts.get(1).sourceKey()).hasSize(40); // 주소가 없으면 소관명+공고명+시작일 해시
        assertThat(drafts.get(1).tags()).isEmpty();
    }

    @Test
    void 키_오류는_재시도하지_않는다() {
        String xml = "<OpenAPI_ServiceResponse><cmmMsgHeader><errMsg>SERVICE ERROR</errMsg>"
                + "<returnAuthMsg>SERVICE_KEY_IS_NOT_REGISTERED_ERROR</returnAuthMsg><returnReasonCode>30</returnReasonCode>"
                + "</cmmMsgHeader></OpenAPI_ServiceResponse>";
        assertThatThrownBy(() -> collector.parseResponse(xml))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("30")
                .matches(e -> !((ApiException) e).retryable());
    }
}
