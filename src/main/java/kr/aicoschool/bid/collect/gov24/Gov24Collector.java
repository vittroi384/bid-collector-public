package kr.aicoschool.bid.collect.gov24;

import kr.aicoschool.bid.collect.*;
import kr.aicoschool.bid.collect.datagokr.DataGoKr;
import kr.aicoschool.bid.config.BidProperties;
import kr.aicoschool.bid.notice.NoticeDraft;
import kr.aicoschool.bid.notice.Source;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 보조금24: 행정안전부 대한민국 공공서비스(혜택) 정보 (data.go.kr 15113968, api.odcloud.kr).
 * - 공고가 아니라 상시 혜택 목록이라 마감일 날짜 필드가 없다. 신청기한 글에 날짜가 있으면 그 마지막 날짜를 마감으로.
 * - 필드 이름이 한글이다.
 * - 증분: cond[수정일시::GTE] = 구간 시작. 응답의 수정일시가 "yyyyMMddHHmmss"(실제 응답으로 확인)라 같은 모양으로 보낸다.
 *   조건 값으로 이 모양을 받아 주는지는 [미확인].
 * - 키 오류는 HTTP 4xx 로 올 수 있어 DataGoKr.get 으로 본문까지 읽어 오류로 남긴다.
 * - 하루 10,000번. 한 번에 바뀐 서비스만 오므로 보통 1~2쪽.
 */
@Component
public class Gov24Collector implements SourceCollector {

    static final String BASE = "https://api.odcloud.kr/api/gov24/v3/serviceList";
    private static final int ROWS = 100; // perPage 상한 [미확인]
    private static final int MAX_PAGES = 100;

    private final RestClient http;
    private final JsonMapper json;
    private final BidProperties props;

    public Gov24Collector(RestClient publicApiClient, JsonMapper json, BidProperties props) {
        this.http = publicApiClient;
        this.json = json;
        this.props = props;
    }

    @Override
    public Source source() {
        return Source.GOV24;
    }

    @Override
    public boolean enabled() {
        return props.keys().dataGoKr() != null && !props.keys().dataGoKr().isBlank();
    }

    @Override
    public boolean usesWindow() {
        return true;
    }

    @Override
    public List<NoticeDraft> fetch(CollectWindow window) {
        List<NoticeDraft> out = new ArrayList<>();
        for (int page = 1; page <= MAX_PAGES; page++) {
            int pageNo = page;
            String body = Retry.call("보조금24 " + pageNo + "쪽",
                    () -> DataGoKr.get(http, uri(window, pageNo), "보조금24"));
            JsonNode root = parseResponse(body);
            List<JsonNode> items = Parse.items(root.path("data"));
            for (JsonNode item : items) {
                if (forBusiness(item)) {
                    out.add(toDraft(item));
                }
            }
            if (items.isEmpty() || page * ROWS >= root.path("matchCount").asInt(root.path("totalCount").asInt(0))) {
                break;
            }
        }
        return out;
    }

    /** 키와 한글·대괄호가 든 조건 이름을 모두 인코딩한다. */
    URI uri(CollectWindow w, int page) {
        DateTimeFormatter f = DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(props.zone());
        return UriComponentsBuilder.fromUriString(BASE)
                .queryParam("serviceKey", "{key}")
                .queryParam("page", page)
                .queryParam("perPage", ROWS)
                .queryParam("returnType", "JSON")
                .queryParam("cond[수정일시::GTE]", f.format(w.from()))
                .encode()
                .buildAndExpand(Map.of("key", props.keys().dataGoKr()))
                .toUri();
    }

    /** 오류는 {"code":-4,"msg":"등록되지 않은 인증키 입니다."} 모양 (조사 때 확인). */
    JsonNode parseResponse(String body) {
        JsonNode root = json.readTree(body == null || body.isBlank() ? "{}" : body);
        if (!root.has("data")) {
            int code = root.path("code").asInt(0);
            // -4 키 없음/미등록, -401 인증 실패 [미확인]: 다시 해도 안 됨
            throw new ApiException("보조금24 오류 " + code + ": " + root.path("msg").asString(""), code != -4 && code != -401);
        }
        return root;
    }

    /**
     * 보조금24 는 개인·가구 복지(돌봄, 월세 지원 등)가 대부분이라 회사가 받을 수 있는 것만 남긴다.
     * 사용자구분 실제 값(12-14): "개인", "가구", "소상공인", "법인/시설/단체", 여럿이면 "||" 로 이어짐.
     */
    static boolean forBusiness(JsonNode item) {
        String who = Parse.text(item, "사용자구분");
        return who != null && (who.contains("법인") || who.contains("소상공인"));
    }

    NoticeDraft toDraft(JsonNode item) {
        return new NoticeDraft(
                Source.GOV24,
                Parse.text(item, "서비스ID"),
                Parse.text(item, "서비스명"),
                Parse.text(item, "소관기관명"),
                Parse.text(item, "접수기관"),
                Parse.text(item, "서비스분야"),
                null,
                Parse.instant(Parse.text(item, "등록일시"), props.zone()),
                Parse.lastDateAsDeadline(Parse.text(item, "신청기한"), props.zone()), // 자유 글 [미확인]
                Parse.text(item, "상세조회URL"),
                null, // 금액 필드 없음 (지원내용 글 안에만 있음)
                item.toString(),
                List.of());
    }
}
