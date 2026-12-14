package kr.aicoschool.bid.collect.g2baward;

import kr.aicoschool.bid.award.Award;
import kr.aicoschool.bid.collect.ApiException;
import kr.aicoschool.bid.collect.CollectWindow;
import kr.aicoschool.bid.collect.Parse;
import kr.aicoschool.bid.collect.datagokr.DataGoKr;
import kr.aicoschool.bid.config.BidProperties;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 실제 응답(12-14, 개인정보 필드는 빼고 저장한 것)으로 파싱 테스트. 서버는 부르지 않는다. */
class G2bAwardCollectorTest {

    private final G2bAwardCollector collector = new G2bAwardCollector(RestClient.create(), JsonMapper.builder().build(),
            new BidProperties(ZoneId.of("Asia/Seoul"), new BidProperties.Collect("", 7, 60),
                    new BidProperties.Keys("ab+cd/ef==", "", "")), null);

    private static String resource(String path) throws IOException {
        try (InputStream in = G2bAwardCollectorTest.class.getResourceAsStream(path)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private List<JsonNode> items(String path) throws IOException {
        return Parse.items(collector.parseResponse(resource(path)).path("body").path("items"));
    }

    @Test
    void 키와_구간을_넣는다() {
        var w = new CollectWindow(Instant.parse("2026-12-14T00:00:00Z"), Instant.parse("2026-12-14T06:00:00Z"));
        String uri = collector.uri("getScsbidListSttusServc", w, 2).toString();
        assertThat(uri).startsWith("https://apis.data.go.kr/1230000/as/ScsbidInfoService/getScsbidListSttusServc?")
                .contains("serviceKey=ab%2Bcd%2Fef%3D%3D").contains("type=json").contains("inqryDiv=1")
                .contains("inqryBgnDt=202612140900").contains("inqryEndDt=202612141500").contains("pageNo=2");
    }

    @Test
    void 구간은_6일씩_자른다() {
        var w = new CollectWindow(Instant.parse("2026-12-01T00:00:00Z"), Instant.parse("2026-12-14T00:00:00Z"));
        assertThat(w.split(G2bAwardCollector.MAX_SPAN))
                .allSatisfy(p -> assertThat(Duration.between(p.from(), p.to())).isLessThanOrEqualTo(Duration.ofDays(6)))
                .hasSize(3);
    }

    @Test
    void 용역_낙찰을_읽는다() throws IOException {
        List<JsonNode> items = items("/award/servc-real.json");
        assertThat(items).hasSize(3);
        Award a = collector.toAward(items.getFirst(), "용역");
        assertThat(a.bidNtceNo()).isEqualTo("R26BK01853076");
        assertThat(a.bidNtceOrd()).isEqualTo("000");
        assertThat(a.bidClsfcNo()).isEqualTo("0");
        assertThat(a.rbidNo()).isEqualTo("000");
        assertThat(a.title()).isEqualTo("2027년 광주과학기술원 사업장(의료)폐기물 처리용역");
        assertThat(a.demandOrg()).isEqualTo("광주과학기술원");
        assertThat(a.winner()).isEqualTo("(주)삼우");
        assertThat(a.winnerBizno()).isEqualTo("3058139262");
        assertThat(a.amount()).isEqualTo(93_353_770L);
        assertThat(a.rate()).isEqualByComparingTo(new BigDecimal("86.58"));
        assertThat(a.bidders()).isEqualTo(8);
        assertThat(a.openedAt()).isEqualTo(Instant.parse("2026-12-02T02:37:28Z"));
        assertThat(a.finalDate()).isEqualTo(LocalDate.of(2026, 12, 11));
        assertThat(a.division()).isEqualTo("용역");
    }

    @Test
    void 낙찰률이_비면_null() throws IOException {
        Award a = collector.toAward(items("/award/servc-real.json").get(2), "용역");
        assertThat(a.bidNtceNo()).isEqualTo("R26BK01822464");
        assertThat(a.bidClsfcNo()).isEqualTo("1");
        assertThat(a.rate()).isNull();
    }

    @Test
    void 물품_낙찰도_같은_모양() throws IOException {
        Award a = collector.toAward(items("/award/thng-real.json").getFirst(), "물품");
        assertThat(a.bidNtceNo()).isEqualTo("R26BK01875164");
        assertThat(a.winner()).isEqualTo("(주)제일설비");
        assertThat(a.rate()).isEqualByComparingTo(new BigDecimal("88.653"));
        assertThat(a.division()).isEqualTo("물품");
    }

    @Test
    void 대표자_주소_전화_담당자는_원본에서도_뺀다() {
        JsonNode item = JsonMapper.builder().build().readTree("""
                {"bidNtceNo":"R26BK00000001","bidNtceOrd":"000","bidClsfcNo":"0","rbidNo":"000","bidNtceNm":"시험 용역",
                 "bidwinnrNm":"시험회사","bidwinnrBizno":"123-45-67890","bidwinnrCeoNm":"가나다","bidwinnrAdrs":"어딘가 1",
                 "bidwinnrTelNo":"010-0000-0000","fnlSucsfCorpOfcl":"라마바","sucsfbidAmt":"1000","sucsfbidRate":"90"}""");
        Award a = collector.toAward(item, "용역");
        assertThat(a.raw()).doesNotContain("bidwinnrCeoNm", "bidwinnrAdrs", "bidwinnrTelNo", "fnlSucsfCorpOfcl", "가나다", "010-");
        assertThat(a.raw()).contains("시험회사");
        assertThat(a.winnerBizno()).isEqualTo("1234567890");
    }

    @Test
    void 공고번호가_없으면_버린다() {
        JsonNode item = JsonMapper.builder().build().readTree("{\"bidNtceNm\":\"번호 없음\"}");
        assertThat(collector.toAward(item, "용역")).isNull();
    }

    @Test
    void 승인_전_키는_건너뜀으로_본다() {
        // 게이트웨이 403 + JSON (실제로 이 모양이 왔음, 12-14)
        String body = "{\"OpenAPI_ServiceResponse\":{\"cmmMsgHeader\":{\"errMsg\":\"SERVICE_KEY_IS_NOT_REGISTERED_ERROR\","
                + "\"returnAuthMsg\":\"등록되지 않은 서비스키\",\"returnReasonCode\":\"30\"}}}";
        ApiException e = catchApi(() -> DataGoKr.checkGateway("나라장터 낙찰", body));
        assertThat(G2bAwardCollector.notApproved(new IllegalStateException("감쌈", e))).isTrue();

        String denied = "<OpenAPI_ServiceResponse><cmmMsgHeader><errMsg>SERVICE ERROR</errMsg><returnAuthMsg>SERVICE_ACCESS_DENIED_ERROR</returnAuthMsg>"
                + "<returnReasonCode>20</returnReasonCode></cmmMsgHeader></OpenAPI_ServiceResponse>";
        assertThat(G2bAwardCollector.notApproved(catchApi(() -> DataGoKr.checkGateway("나라장터 낙찰", denied)))).isTrue();

        String limit = "<OpenAPI_ServiceResponse><cmmMsgHeader><returnReasonCode>22</returnReasonCode></cmmMsgHeader></OpenAPI_ServiceResponse>";
        assertThat(G2bAwardCollector.notApproved(catchApi(() -> DataGoKr.checkGateway("나라장터 낙찰", limit)))).isFalse();
    }

    @Test
    void 조달청_입력_오류는_재시도하지_않는_오류가_아니다_그대로_실패() {
        String body = "{\"nkoneps.com.response.ResponseError\":{\"header\":{\"resultCode\":\"07\",\"resultMsg\":\"입력범위값 초과 에러\"}}}";
        assertThatThrownBy(() -> collector.parseResponse(body)).isInstanceOf(ApiException.class).hasMessageContaining("07");
        assertThat(G2bAwardCollector.notApproved(catchApi(() -> collector.parseResponse(body)))).isFalse();
    }

    @Test
    void 데이터_없음_03은_빈_결과() {
        String body = "{\"response\":{\"header\":{\"resultCode\":\"03\",\"resultMsg\":\"NO_DATA\"},\"body\":{\"items\":[],\"totalCount\":0}}}";
        assertThat(Parse.items(collector.parseResponse(body).path("body").path("items"))).isEmpty();
    }

    @Test
    void 숫자_도우미() {
        assertThat(G2bAwardCollector.rate("")).isNull();
        assertThat(G2bAwardCollector.rate("abc")).isNull();
        assertThat(G2bAwardCollector.rate("0")).isNull();
        assertThat(G2bAwardCollector.count("12")).isEqualTo(12);
        assertThat(G2bAwardCollector.count("x")).isNull();
        assertThat(G2bAwardCollector.date("2026-12-11")).isEqualTo(LocalDate.of(2026, 12, 11));
        assertThat(G2bAwardCollector.bizno("12345")).isEqualTo("12345");
    }

    private static ApiException catchApi(Runnable r) {
        try {
            r.run();
        } catch (ApiException e) {
            return e;
        }
        throw new AssertionError("ApiException 이 나야 함");
    }
}
