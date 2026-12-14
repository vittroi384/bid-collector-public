package kr.aicoschool.bid.collect.kstartup;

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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * K-Startup 지원사업 공고 (data.go.kr 15125364, kisedKstartupService02 / getAnnouncementInformation02).
 * - 게시일 필드가 없다 → 구간 없이 "모집 중"(rcrt_prgs_yn=Y) 공고를 매번 전부 받는다.
 *   새 공고 판단은 pbanc_sn 이 처음 보이는지: IngestService 가 (출처, 키)로 처음 넣을 때 firstSeenAt 을 남긴다.
 * - 상세 URL 은 detl_pg_url (설계서 v3.0 예시값 기준. 포털 Swagger 와 뜻이 반대로 적혀 있음). 스킴 없이 올 수 있음.
 * - 실제 응답(2026-12-14): data 는 평평한 배열(data.item 아님), 빈 값은 JSON null, pbanc_sn 은 숫자,
 *   pbanc_rcpt_end_dt 는 yyyyMMdd, detl_pg_url 은 https 주소. data.item 모양도 같이 받는다.
 */
@Component
public class KstartupCollector implements SourceCollector {

    static final String BASE = "https://apis.data.go.kr/B552735/kisedKstartupService02/getAnnouncementInformation02";
    static final String ORIGIN = "https://www.k-startup.go.kr";
    private static final int ROWS = 100; // perPage 상한 [미확인]
    private static final int MAX_PAGES = 30;

    private final RestClient http;
    private final JsonMapper json;
    private final BidProperties props;

    public KstartupCollector(RestClient publicApiClient, JsonMapper json, BidProperties props) {
        this.http = publicApiClient;
        this.json = json;
        this.props = props;
    }

    @Override
    public Source source() {
        return Source.KSTARTUP;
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
        for (int page = 1; page <= MAX_PAGES; page++) {
            int pageNo = page;
            String body = Retry.call("K-Startup " + pageNo + "쪽",
                    () -> DataGoKr.get(http, uri(pageNo), "K-Startup"));
            JsonNode root = parseResponse(body);
            List<JsonNode> items = Parse.items(root.path("data"));
            for (JsonNode item : items) {
                out.add(toDraft(item));
            }
            int total = root.path("matchCount").asInt(root.path("totalCount").asInt(0));
            if (items.isEmpty() || page * ROWS >= total) {
                break;
            }
        }
        return out;
    }

    URI uri(int page) {
        return UriComponentsBuilder.fromUriString(BASE)
                .queryParam("serviceKey", "{key}")
                .queryParam("page", page)
                .queryParam("perPage", ROWS)
                .queryParam("returnType", "json")
                .queryParam("cond[rcrt_prgs_yn::EQ]", "Y")
                .encode()
                .buildAndExpand(Map.of("key", props.keys().dataGoKr()))
                .toUri();
    }

    /** 게이트웨이 오류(XML·JSON)는 DataGoKr. JSON 인데 data 가 없으면 code/msg 또는 header.resultCode 로 본다 [미확인]. */
    JsonNode parseResponse(String body) {
        DataGoKr.checkGateway("K-Startup", body);
        JsonNode root = json.readTree(body == null || body.isBlank() ? "{}" : body);
        if (!root.has("data")) {
            String c = root.path("code").asString(root.path("header").path("resultCode").asString("?"));
            String m = root.path("msg").asString(root.path("header").path("resultMsg").asString(""));
            throw new ApiException("K-Startup 오류 " + c + ": " + m, DataGoKr.retryable(c) && !c.equals("-4") && !c.equals("-401"));
        }
        return root;
    }

    NoticeDraft toDraft(JsonNode item) {
        String title = Parse.text(item, "biz_pbanc_nm");
        if (title == null) {
            title = Parse.text(item, "intg_pbanc_biz_nm");
        }
        return new NoticeDraft(
                Source.KSTARTUP,
                Parse.text(item, "pbanc_sn"),
                title,
                Parse.text(item, "pbanc_ntrp_nm"),
                Parse.text(item, "sprv_inst"),
                Parse.text(item, "supt_biz_clsfc"),
                Parse.text(item, "supt_regin"),
                Parse.instant(Parse.text(item, "pbanc_rcpt_bgng_dt"), props.zone()), // 게시일 필드가 없어 접수 시작일로
                Parse.deadline(Parse.text(item, "pbanc_rcpt_end_dt"), props.zone()),
                Parse.url(Parse.text(item, "detl_pg_url"), ORIGIN),
                null, // 금액 숫자 필드 없음
                item.toString(),
                List.of());
    }
}
