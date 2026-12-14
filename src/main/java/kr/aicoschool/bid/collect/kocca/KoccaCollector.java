package kr.aicoschool.bid.collect.kocca;

import kr.aicoschool.bid.collect.*;
import kr.aicoschool.bid.config.BidProperties;
import kr.aicoschool.bid.notice.NoticeDraft;
import kr.aicoschool.bid.notice.Source;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * KOCCA 한국콘텐츠진흥원 지원사업 공고 (kocca.kr/api/pims/List.do). 키는 data.go.kr 것이 아니라 KOCCA 서비스키.
 * - 조회 기간 파라미터 이름(startDt / viewStartDt)과 기준(등록일인지)이 [미확인]이라 날짜 조건 없이 앞 PAGES 쪽만 읽는다.
 *   최신 글이 앞에 온다는 것도 [미확인]. listCount 는 그 쪽의 건수로 보여(실제 응답) 쪽 건수가 numOfRows 보다 적으면 멈춘다.
 * - 실제 응답(2026-12-14)의 항목: rnum, title, intcNoSeq, cate, hit, regDt, link(스킴 없음), startDt, endDt, content. 날짜는 yyyyMMdd.
 *   명세의 다른 이름(regDate, cata, viewStartDt/viewEndDt)과 epoch 밀리초(입찰 API 샘플)도 받아 둔다.
 * - 제목은 목록에서 "..." 로 잘린다. 본문 앞줄에 "(공모명) …" 이 있으면 그 이름을 제목으로 쓴다.
 * - 결과코드: INFO-000 정상, INFO-200 결과 없음, INFO-100 잘못된 키, ERROR-001~003 파라미터 오류.
 */
@Component
public class KoccaCollector implements SourceCollector {

    static final String BASE = "https://kocca.kr/api/pims/List.do";
    static final String ORIGIN = "https://www.kocca.kr";
    static final int PAGES = 3;
    private static final int ROWS = 100; // 명세 최대 100

    private final RestClient http;
    private final JsonMapper json;
    private final BidProperties props;

    public KoccaCollector(RestClient publicApiClient, JsonMapper json, BidProperties props) {
        this.http = publicApiClient;
        this.json = json;
        this.props = props;
    }

    @Override
    public Source source() {
        return Source.KOCCA;
    }

    @Override
    public boolean enabled() {
        return props.keys().kocca() != null && !props.keys().kocca().isBlank();
    }

    @Override
    public boolean usesWindow() {
        return false;
    }

    @Override
    public List<NoticeDraft> fetch(CollectWindow ignored) {
        List<NoticeDraft> out = new ArrayList<>();
        for (int page = 1; page <= PAGES; page++) {
            int pageNo = page;
            String body = Retry.call("KOCCA " + pageNo + "쪽",
                    () -> http.get().uri(uri(pageNo)).retrieve().body(String.class));
            List<JsonNode> items = parse(body);
            for (JsonNode item : items) {
                out.add(toDraft(item));
            }
            if (items.size() < ROWS) {
                break;
            }
        }
        return out;
    }

    URI uri(int page) {
        return UriComponentsBuilder.fromUriString(BASE)
                .queryParam("serviceKey", "{key}")
                .queryParam("pageNo", page)
                .queryParam("numOfRows", ROWS)
                .encode()
                .buildAndExpand(Map.of("key", props.keys().kocca()))
                .toUri();
    }

    List<JsonNode> parse(String body) {
        JsonNode info = json.readTree(body == null || body.isBlank() ? "{}" : body).path("INFO");
        String code = info.path("resultCode").asString("");
        if ("INFO-200".equals(code)) {
            return List.of();
        }
        if (!"INFO-000".equals(code)) {
            String msg = first(info, "resultMgs", "resultMsg");
            // 키 오류(INFO-100)·파라미터 오류(ERROR-*)는 다시 해도 같다
            boolean retryable = !(code.equals("INFO-100") || code.startsWith("ERROR-"));
            throw new ApiException("KOCCA 오류 " + code + ": " + (msg == null ? "" : msg.strip()), retryable);
        }
        List<JsonNode> out = new ArrayList<>();
        info.path("list").forEach(out::add);
        return out;
    }

    NoticeDraft toDraft(JsonNode item) {
        return new NoticeDraft(
                Source.KOCCA,
                Parse.text(item, "intcNoSeq"),
                title(item),
                "한국콘텐츠진흥원",
                null,
                first(item, "cata", "cate"),
                null,
                date(first(item, "regDate", "regDt"), false),
                date(first(item, "endDt", "viewEndDt"), true),
                Parse.url(Parse.text(item, "link"), ORIGIN),
                null,
                item.toString(),
                List.of());
    }

    /** 잘린 제목("...")이면 본문 앞 세 줄에서 "(공모명) 이름" 을 찾아 쓴다. 없으면 잘린 제목 그대로. */
    static String title(JsonNode item) {
        String title = Parse.text(item, "title");
        String content = Parse.text(item, "content");
        if (title == null || !title.endsWith("...") || content == null) {
            return title;
        }
        String[] lines = content.split("\\r?\\n", 4);
        for (int i = 0; i < Math.min(3, lines.length); i++) {
            int at = lines[i].indexOf("(공모명)");
            if (at >= 0) {
                String name = lines[i].substring(at + "(공모명)".length()).strip();
                return name.isEmpty() ? title : name;
            }
        }
        return title;
    }

    private static String first(JsonNode node, String a, String b) {
        String v = Parse.text(node, a);
        return v != null ? v : Parse.text(node, b);
    }

    /** YYYYMMDD(또는 Parse 가 읽는 다른 모양) 또는 epoch 밀리초. 숫자만 13자리면 밀리초로 본다(12자리 yyyyMMddHHmm 과 구별). */
    Instant date(String s, boolean deadline) {
        if (s == null) {
            return null;
        }
        if (s.length() == 13 && s.chars().allMatch(Character::isDigit)) {
            return Instant.ofEpochMilli(Long.parseLong(s));
        }
        return deadline ? Parse.deadline(s, props.zone()) : Parse.instant(s, props.zone());
    }
}
