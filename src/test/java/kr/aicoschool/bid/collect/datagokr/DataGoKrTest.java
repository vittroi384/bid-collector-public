package kr.aicoschool.bid.collect.datagokr;

import kr.aicoschool.bid.collect.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class DataGoKrTest {

    // 실제 응답(2026-12-14): 등록되지 않은 키로 부르면 HTTP 403 과 함께 오는 JSON
    static final String KEY_ERROR_JSON = "{\"OpenAPI_ServiceResponse\":{\"cmmMsgHeader\":{\"errMsg\":\"SERVICE_KEY_IS_NOT_REGISTERED_ERROR\","
            + "\"returnAuthMsg\":\"등록되지 않은 서비스키\",\"returnReasonCode\":\"30\"}}}";
    private static final URI URL = URI.create("https://apis.data.go.kr/x/y?serviceKey=k");

    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void HTTP_403_JSON_키_오류는_본문을_읽어_재시도_안_하는_오류로() {
        var builder = RestClient.builder();
        var server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(URL.toString()))
                .andRespond(withStatus(HttpStatus.FORBIDDEN).contentType(MediaType.APPLICATION_JSON).body(KEY_ERROR_JSON));
        RestClient http = builder.build();

        assertThatThrownBy(() -> DataGoKr.get(http, URL, "나라장터"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("오류 30")
                .hasMessageContaining("SERVICE_KEY_IS_NOT_REGISTERED_ERROR")
                .matches(e -> !((ApiException) e).retryable());
        server.verify();
    }

    @Test
    void 알_수_없는_5xx_는_재시도_4xx_는_안_함() {
        var builder = RestClient.builder();
        var server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(URL.toString())).andRespond(withStatus(HttpStatus.BAD_GATEWAY).body("bad gateway"));
        server.expect(requestTo(URL.toString())).andRespond(withStatus(HttpStatus.NOT_FOUND).body("not found"));
        RestClient http = builder.build();

        assertThatThrownBy(() -> DataGoKr.get(http, URL, "x")).matches(e -> ((ApiException) e).retryable());
        assertThatThrownBy(() -> DataGoKr.get(http, URL, "x")).matches(e -> !((ApiException) e).retryable());
    }

    @Test
    void 정상_본문은_그대로() {
        var builder = RestClient.builder();
        var server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(URL.toString())).andRespond(withSuccess("{\"한글\":1}", MediaType.APPLICATION_JSON));
        assertThat(DataGoKr.get(builder.build(), URL, "x")).isEqualTo("{\"한글\":1}");
    }

    @Test
    void 정상_상태로_온_JSON_게이트웨이_오류도_잡는다() {
        assertThatThrownBy(() -> DataGoKr.standard("나라장터", json, KEY_ERROR_JSON, List.of("00")))
                .isInstanceOf(ApiException.class)
                .matches(e -> !((ApiException) e).retryable());
    }

    @Test
    void XML_한도_초과는_재시도_안_함() {
        String xml = "<OpenAPI_ServiceResponse><cmmMsgHeader><errMsg>SERVICE ERROR</errMsg>"
                + "<returnAuthMsg>LIMITED_NUMBER_OF_SERVICE_REQUESTS_EXCEEDS_ERROR</returnAuthMsg><returnReasonCode>22</returnReasonCode>"
                + "</cmmMsgHeader></OpenAPI_ServiceResponse>";
        assertThatThrownBy(() -> DataGoKr.checkGateway("x", xml))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("22")
                .matches(e -> !((ApiException) e).retryable());
    }

    @Test
    void 서비스_오류_코드는_재시도() {
        String err = "{\"response\":{\"header\":{\"resultCode\":\"04\",\"resultMsg\":\"HTTP ERROR\"}}}";
        assertThatThrownBy(() -> DataGoKr.standard("x", json, err, List.of("00")))
                .matches(e -> ((ApiException) e).retryable());
    }

    @Test
    void 조달청_입력_오류_모양도_코드와_메시지를_읽는다() {
        // 실제 응답(2026-12-14): 7일 구간으로 부르면 HTTP 200 과 함께 이 JSON
        String body = "{\"nkoneps.com.response.ResponseError\":{\"header\":{\"resultCode\":\"07\",\"resultMsg\":\"입력범위값 초과 에러\"}}}";
        try {
            DataGoKr.standard("나라장터", JsonMapper.builder().build(), body, List.of("00"));
            org.junit.jupiter.api.Assertions.fail("오류여야 함");
        } catch (ApiException e) {
            assertThat(e.getMessage()).contains("07").contains("입력범위값 초과");
        }
    }
}
