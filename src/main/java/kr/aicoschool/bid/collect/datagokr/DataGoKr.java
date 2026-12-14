package kr.aicoschool.bid.collect.datagokr;

import kr.aicoschool.bid.collect.ApiException;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * data.go.kr 게이트웨이(apis.data.go.kr) 공통 응답 처리. data.go.kr 수집기들이 같이 쓴다.
 * - 키 오류·한도 초과는 게이트웨이가 OpenAPI_ServiceResponse.cmmMsgHeader 로 준다. XML 일 때도, HTTP 403 + JSON 일 때도 있다(실제 응답으로 확인):
 *   {"OpenAPI_ServiceResponse":{"cmmMsgHeader":{"errMsg":"SERVICE_KEY_IS_NOT_REGISTERED_ERROR","returnAuthMsg":"등록되지 않은 서비스키","returnReasonCode":"30"}}}
 * - returnReasonCode 20·22·30·31·32(권한 없음·한도 초과·키 없음·키 만료·도메인/IP)는 다시 불러도 안 된다 → 재시도 안 함.
 */
public final class DataGoKr {

    private static final List<String> FATAL = List.of("20", "22", "30", "31", "32");
    private static final Pattern XML_MSG = Pattern.compile("<(?:returnAuthMsg|errMsg|resultMsg)>([^<]*)<");
    private static final Pattern XML_CODE = Pattern.compile("<(?:returnReasonCode|resultCode)>([^<]*)<");

    private DataGoKr() {
    }

    /**
     * GET 해서 본문을 문자열(UTF-8)로. 4xx·5xx 에도 본문을 읽어 게이트웨이 오류면 그 코드로 ApiException 을 낸다.
     * 알 수 없는 오류 본문이면 5xx·429 는 재시도, 나머지 4xx 는 재시도 안 함.
     */
    public static String get(RestClient http, URI uri, String label) {
        return http.get().uri(uri).exchange((req, res) -> {
            String body = new String(res.getBody().readAllBytes(), StandardCharsets.UTF_8);
            HttpStatusCode status = res.getStatusCode();
            if (status.isError()) {
                checkGateway(label, body);
                throw new ApiException(label + " HTTP " + status.value() + ": " + abbreviate(body),
                        status.is5xxServerError() || status.value() == 429);
            }
            return body;
        });
    }

    /** XML 이면 결과코드를 읽어 오류로. JSON 의 OpenAPI_ServiceResponse 도 오류로. 둘 다 아니면 그냥 돌아간다. */
    public static void checkGateway(String label, String body) {
        String b = body == null ? "" : body.strip();
        if (b.startsWith("<")) {
            Matcher msg = XML_MSG.matcher(b);
            Matcher code = XML_CODE.matcher(b);
            String c = code.find() ? code.group(1) : "?";
            throw new ApiException(label + " 오류 " + c + ": " + (msg.find() ? msg.group(1) : abbreviate(b)), retryable(c));
        }
        int at = b.indexOf("\"OpenAPI_ServiceResponse\"");
        if (at >= 0) {
            Matcher code = Pattern.compile("\"returnReasonCode\"\\s*:\\s*\"?([^\",}]*)").matcher(b);
            Matcher msg = Pattern.compile("\"(?:returnAuthMsg|errMsg)\"\\s*:\\s*\"([^\"]*)\"").matcher(b);
            String c = code.find() ? code.group(1).strip() : "?";
            throw new ApiException(label + " 오류 " + c + ": " + (msg.find() ? msg.group(1) : abbreviate(b)), retryable(c));
        }
    }

    /**
     * response.header.resultCode 모양(나라장터·사전규격·기획예산처·기업마당)을 읽어 response 노드를 돌려준다.
     * okCodes 에 없는 코드면 오류.
     */
    public static JsonNode standard(String label, JsonMapper json, String body, List<String> okCodes) {
        checkGateway(label, body);
        JsonNode root = json.readTree(body == null || body.isBlank() ? "{}" : body);
        // 조달청 계열은 입력 오류를 {"nkoneps.com.response.ResponseError":{"header":{...}}} 로 준다(12-14 실제: 07 입력범위값 초과)
        JsonNode res = root.has("response") ? root.path("response")
                : root.has("nkoneps.com.response.ResponseError") ? root.path("nkoneps.com.response.ResponseError") : root;
        String code = res.path("header").path("resultCode").asString("");
        if (!okCodes.contains(code)) {
            throw new ApiException(label + " 오류 " + code + ": " + res.path("header").path("resultMsg").asString(""), retryable(code));
        }
        return res;
    }

    public static boolean retryable(String code) {
        return !FATAL.contains(code);
    }

    private static String abbreviate(String s) {
        return s.length() > 300 ? s.substring(0, 300) : s;
    }
}
