package kr.aicoschool.bid.collect.g2bprespec;

import kr.aicoschool.bid.collect.ApiException;
import kr.aicoschool.bid.collect.CollectWindow;
import kr.aicoschool.bid.collect.Parse;
import kr.aicoschool.bid.config.BidProperties;
import kr.aicoschool.bid.notice.NoticeDraft;
import kr.aicoschool.bid.notice.Tags;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class G2bPrespecCollectorTest {

    private final G2bPrespecCollector collector = new G2bPrespecCollector(RestClient.create(), JsonMapper.builder().build(),
            new BidProperties(ZoneId.of("Asia/Seoul"), new BidProperties.Collect("", 7, 60),
                    new BidProperties.Keys("ab+cd/ef==", "", "")));

    // 명세 기준 예시, 실제 응답 아님 (필드 이름은 클래스 주석의 [미확인] 목록)
    private static final String OK = """
            {"response":{"header":{"resultCode":"00","resultMsg":"정상"},
             "body":{"items":[
               {"bfSpecRgstNo":"R26BD00012345","prdctClsfcNoNm":"교육청 AI 학습 플랫폼 구축","orderInsttNm":"강원특별자치도교육청",
                "rlDminsttNm":"강원특별자치도교육청","rcptDt":"2026-12-14 10:00:00","opninRgstClseDt":"2026-12-19 18:00:00",
                "asignBdgtAmt":"250000000","swBizObjYn":"Y"},
               {"bfSpecRgstNo":"R26BD00012346","prdctClsfcNoNm":"홍보 영상 제작","swBizObjYn":"N"}],
              "numOfRows":100,"pageNo":1,"totalCount":2}}}
            """;

    @Test
    void 키와_구간을_넣는다() {
        var w = new CollectWindow(Instant.parse("2026-12-14T00:00:00Z"), Instant.parse("2026-12-14T06:00:00Z"));
        String uri = collector.uri(w, 1).toString();
        assertThat(uri).contains("/getPublicPrcureThngInfoServc?").contains("serviceKey=ab%2Bcd%2Fef%3D%3D")
                .contains("inqryBgnDt=202612140900");
    }

    @Test
    void 정상_응답을_공고로_SW사업_표시() {
        var items = Parse.items(collector.parseResponse(OK).path("body").path("items"));
        NoticeDraft d = collector.toDraft(items.getFirst());
        assertThat(d.sourceKey()).isEqualTo("R26BD00012345");
        assertThat(d.title()).isEqualTo("교육청 AI 학습 플랫폼 구축");
        assertThat(d.amount()).isEqualTo(250_000_000L);
        assertThat(d.deadlineAt()).isEqualTo(Instant.parse("2026-12-19T09:00:00Z"));
        // 예시의 발주기관이 강원특별자치도교육청이라 강원교육도 붙는다
        assertThat(d.tags()).containsExactly(Tags.PRESPEC, Tags.SW_BIZ, Tags.GANGWON_EDU);
        assertThat(collector.toDraft(items.get(1)).tags()).containsExactly(Tags.PRESPEC);
    }

    @Test
    void 한도_초과는_재시도하지_않는다() {
        String xml = "<OpenAPI_ServiceResponse><cmmMsgHeader><errMsg>SERVICE ERROR</errMsg>"
                + "<returnAuthMsg>LIMITED_NUMBER_OF_SERVICE_REQUESTS_EXCEEDS_ERROR</returnAuthMsg><returnReasonCode>22</returnReasonCode>"
                + "</cmmMsgHeader></OpenAPI_ServiceResponse>";
        assertThatThrownBy(() -> collector.parseResponse(xml))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("22")
                .matches(e -> !((ApiException) e).retryable());
    }

    @Test
    void 실제_응답_사본을_공고로() throws Exception {
        // 실제 응답(2026-12-14) 1건. 담당자 이름·전화는 지운 사본
        String body;
        try (var in = getClass().getResourceAsStream("/g2bprespec/list-real.json")) {
            body = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
        var items = Parse.items(collector.parseResponse(body).path("body").path("items"));
        assertThat(items).hasSize(1);
        NoticeDraft d = collector.toDraft(items.getFirst());
        assertThat(d.sourceKey()).isEqualTo("R26BD00314930");
        assertThat(d.title()).isEqualTo("2027년 의왕시청소년수련관 청소용역"); // 앞 공백 제거
        assertThat(d.kind()).isEqualTo("일반용역 · 사전규격");
        assertThat(d.amount()).isEqualTo(113_454_470L);
        assertThat(d.postedAt()).isEqualTo(Instant.parse("2026-12-10T22:48:25Z"));
        assertThat(d.deadlineAt()).isEqualTo(Instant.parse("2026-12-14T02:00:00Z"));
        assertThat(d.detailUrl()).isNull();
        assertThat(d.tags()).containsExactly(Tags.PRESPEC); // swBizObjYn=N
    }
}
