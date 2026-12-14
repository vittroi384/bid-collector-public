package kr.aicoschool.bid.collect.msit;

import kr.aicoschool.bid.collect.*;
import kr.aicoschool.bid.collect.datagokr.DataGoKr;
import kr.aicoschool.bid.collect.detail.DeadlineText;
import kr.aicoschool.bid.collect.detail.DetailDeadlines;
import kr.aicoschool.bid.collect.detail.DetailText;
import kr.aicoschool.bid.config.BidProperties;
import kr.aicoschool.bid.notice.NoticeDraft;
import kr.aicoschool.bid.notice.Source;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/**
 * 과학기술정보통신부 사업공고 (data.go.kr 15074634, msitannouncementinfo/businessAnnouncMentList).
 * - 날짜 필터가 없다 → 최신 글이 앞에 온다고 보고 [미확인] 앞 PAGES 쪽만 읽는다. 1시간에 새 공고가 이보다 많을 일은 없다.
 * - 마감일·공고번호 필드가 없다. 공고 키는 viewUrl (120자를 넘으면 SHA-256 앞 40자).
 * - 키 파라미터 이름은 명세대로 ServiceKey (대문자 S).
 * - 응답 모양(실제 응답 2026-12-14로 확인): {"response":[{"header":{..}},{"body":{"items":[{"item":{..}}]}}]}.
 *   response 가 배열이고 항목이 item 으로 한 번 더 감싸여 있다. 보통 모양(response.body.items.item)도 같이 받는다.
 * - 마감일은 viewUrl 상세 쪽(www.msit.go.kr, robots 허용)에서 읽는다(DetailDeadlines: 새 공고·마감일 없는 공고만).
 *   상세 쪽 본문(div.view_cont)은 공고 요약뿐이라 접수 기간이 거의 없다(2026-12-14 실제 쪽에서 확인).
 *   본문에서 못 찾으면 첨부 중 첫 .md 파일(공고문을 부처가 마크다운으로 바꿔 둔 것)을 한 번 더 받아 읽는다.
 */
@Component
public class MsitCollector implements SourceCollector {

    static final String BASE = "https://apis.data.go.kr/1721000/msitannouncementinfo/businessAnnouncMentList";
    static final String ORIGIN = "https://www.msit.go.kr";
    static final int PAGES = 2;
    private static final int ROWS = 50;

    static final String USER_AGENT = "aicoschool-bid-collector/1.0";

    private final RestClient http;
    private final JsonMapper json;
    private final BidProperties props;
    private final DetailDeadlines details;

    public MsitCollector(RestClient publicApiClient, JsonMapper json, BidProperties props, DetailDeadlines details) {
        this.http = publicApiClient;
        this.json = json;
        this.props = props;
        this.details = details;
    }

    @Override
    public Source source() {
        return Source.MSIT;
    }

    @Override
    public boolean enabled() {
        return props.keys().dataGoKr() != null && !props.keys().dataGoKr().isBlank();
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
            String body = Retry.call("과기정통부 " + pageNo + "쪽",
                    () -> DataGoKr.get(http, uri(pageNo), "과기정통부"));
            List<JsonNode> items = items(parseResponse(body));
            for (JsonNode item : items) {
                out.add(toDraft(item));
            }
            if (items.size() < ROWS) {
                break;
            }
        }
        return details.fill(out, this::readDetail);
    }

    private DetailDeadlines.Detail readDetail(NoticeDraft d) {
        LocalDate posted = d.postedAt() == null ? LocalDate.now(props.zone()) : d.postedAt().atZone(props.zone()).toLocalDate();
        DetailDeadlines.pause();
        Document page = parseHtml(get(d.detailUrl()), d.detailUrl());
        var deadline = DeadlineText.extract(DetailText.of(page.selectFirst("div.view_cont")), posted, props.zone());
        String md = mdUrl(page);
        if (deadline == null && md != null) {
            DetailDeadlines.pause();
            deadline = DeadlineText.extract(new String(get(md), StandardCharsets.UTF_8), posted, props.zone());
        }
        return new DetailDeadlines.Detail(null, deadline);
    }

    private byte[] get(String url) {
        return http.get().uri(URI.create(url)).header("User-Agent", USER_AGENT).retrieve().body(byte[].class);
    }

    static Document parseHtml(byte[] body, String url) {
        return Jsoup.parse(new String(body == null ? new byte[0] : body, StandardCharsets.UTF_8), url);
    }

    /** 첨부 목록의 첫 .md 내려받기 주소(공고문). 없으면 null. */
    static String mdUrl(Document page) {
        Element a = page.selectFirst("a[data-ext=md][href*=fileDown.do]");
        return a == null ? null : a.absUrl("href");
    }

    URI uri(int page) {
        return UriComponentsBuilder.fromUriString(BASE)
                .queryParam("ServiceKey", "{key}")
                .queryParam("pageNo", page)
                .queryParam("numOfRows", ROWS)
                .queryParam("returnType", "json")
                .encode()
                .buildAndExpand(Map.of("key", props.keys().dataGoKr()))
                .toUri();
    }

    JsonNode parseResponse(String body) {
        DataGoKr.checkGateway("과기정통부", body);
        JsonNode root = json.readTree(body == null || body.isBlank() ? "{}" : body);
        JsonNode res = root.has("response") ? root.path("response") : root;
        JsonNode header = res.isArray() ? res.path(0).path("header") : res.path("header");
        String code = header.path("resultCode").asString("");
        if (!"00".equals(code)) {
            throw new ApiException("과기정통부 오류 " + code + ": " + header.path("resultMsg").asString(""), DataGoKr.retryable(code));
        }
        return res;
    }

    /** body.items 아래 항목. 항목이 {item:{..}} 로 한 번 더 감싸여 있으면 벗긴다. 응답이 [{header},{body}] 배열이어도 받는다. */
    static List<JsonNode> items(JsonNode res) {
        JsonNode body = res.path("body");
        if (res.isArray()) {
            for (JsonNode part : res) {
                if (part.has("body")) {
                    body = part.path("body");
                }
            }
        }
        List<JsonNode> out = new ArrayList<>();
        for (JsonNode n : Parse.items(body.path("items"))) {
            out.add(n.has("item") && n.path("item").isObject() ? n.path("item") : n);
        }
        return out;
    }

    static String key(String viewUrl) {
        if (viewUrl.length() <= 120) {
            return viewUrl;
        }
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(viewUrl.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash).substring(0, 40);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    NoticeDraft toDraft(JsonNode item) {
        String url = Parse.url(Parse.text(item, "viewUrl"), ORIGIN);
        return new NoticeDraft(
                Source.MSIT,
                key(url == null ? Parse.text(item, "pressDt") + "|" + Parse.text(item, "subject") : url),
                Parse.text(item, "subject"),
                "과학기술정보통신부",
                Parse.text(item, "deptName"),
                "사업공고",
                null,
                Parse.instant(Parse.text(item, "pressDt"), props.zone()),
                null, // 마감일 필드 없음
                url,
                null,
                item.toString(),
                List.of());
    }
}
