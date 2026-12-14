package kr.aicoschool.bid.collect.bizinfo;

import kr.aicoschool.bid.collect.*;
import kr.aicoschool.bid.collect.datagokr.DataGoKr;
import kr.aicoschool.bid.config.BidProperties;
import kr.aicoschool.bid.notice.NoticeDraft;
import kr.aicoschool.bid.notice.Source;
import kr.aicoschool.bid.notice.Tags;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 기업마당 지원사업정보. 기업마당 자체 키(crtfcKey) 대신 같은 데이터를 주는 data.go.kr 15157820
 * (apis.data.go.kr/1421000/bizinfo/pblancBsnsService)를 data.go.kr 키로 부른다.
 * - 마감 안 된 공고만 준다 → 구간 없이 매번 전부 받고(실제 2026-12-14 기준 1,053건 → 100건씩 11쪽 안팎, 하루 4번이면 50번 안팎),
 *   이미 있는 건 DB 에서 고친다.
 * - 응답(실제 응답으로 확인): response.header.resultCode "00", response.body.items.item[], totalCount.
 *   항목: pblancId, pblancNm, pblancUrl(완전한 https 주소), jrsdInsttNm, excInsttNm, pldirSportRealmLclasCodeNm,
 *   creatPnttm("2026-12-11 13:30:59"), reqstBeginEndDe("2026-12-11 ~ 2027-01-21"), hashtags(쉼표 목록) 등.
 * - dataType=json 을 안 주면 XML 로 온다.
 * - BidProperties.keys().bizinfo() 는 이제 쓰지 않는다.
 */
@Component
public class BizinfoCollector implements SourceCollector {

    static final String BASE = "https://apis.data.go.kr/1421000/bizinfo/pblancBsnsService";
    static final String ORIGIN = "https://www.bizinfo.go.kr";
    private static final int ROWS = 100;
    private static final int MAX_PAGES = 50; // 응답이 이상해도 끝없이 돌지 않게

    /** hashtags 안의 시·도 이름 (2026 통합 뒤 "전남광주" 표기도 실제로 보임) */
    static final Set<String> REGIONS = Set.of("서울", "부산", "대구", "인천", "광주", "전남광주", "대전", "울산", "세종",
            "경기", "강원", "충북", "충남", "전북", "전남", "경북", "경남", "제주");
    /** 시·도 이름이 이만큼 이상 붙어 있으면 전국 공고로 본다(17개의 절반 이상) */
    static final int NATIONWIDE_MIN = 9;

    private final RestClient http;
    private final JsonMapper json;
    private final BidProperties props;

    public BizinfoCollector(RestClient publicApiClient, JsonMapper json, BidProperties props) {
        this.http = publicApiClient;
        this.json = json;
        this.props = props;
    }

    @Override
    public Source source() {
        return Source.BIZINFO;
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
            String body = Retry.call("기업마당 " + pageNo + "쪽", () -> DataGoKr.get(http, uri(pageNo), "기업마당"));
            JsonNode res = parseResponse(body);
            List<JsonNode> items = Parse.items(res.path("body").path("items"));
            for (JsonNode item : items) {
                out.add(toDraft(item));
            }
            if (items.isEmpty() || page * ROWS >= res.path("body").path("totalCount").asInt(0)) {
                break;
            }
        }
        return out;
    }

    URI uri(int page) {
        return UriComponentsBuilder.fromUriString(BASE)
                .queryParam("serviceKey", "{key}")
                .queryParam("dataType", "json")
                .queryParam("pageNo", page)
                .queryParam("numOfRows", ROWS)
                .encode()
                .buildAndExpand(Map.of("key", props.keys().dataGoKr()))
                .toUri();
    }

    JsonNode parseResponse(String body) {
        return DataGoKr.standard("기업마당", json, body, List.of("00"));
    }

    NoticeDraft toDraft(JsonNode item) {
        return new NoticeDraft(
                Source.BIZINFO,
                Parse.text(item, "pblancId"),
                Parse.text(item, "pblancNm"),
                Parse.text(item, "jrsdInsttNm"),
                Parse.text(item, "excInsttNm"),
                Parse.text(item, "pldirSportRealmLclasCodeNm"),
                null,
                Parse.instant(Parse.text(item, "creatPnttm"), props.zone()),
                Parse.lastDateAsDeadline(Parse.text(item, "reqstBeginEndDe"), props.zone()),
                Parse.url(Parse.text(item, "pblancUrl"), ORIGIN),
                null,
                item.toString(),
                gangwon(item) ? List.of(Tags.GANGWON) : List.of());
    }

    /**
     * 강원 공고인지.
     * - 제목 머리말이 "[강원]"이면 강원.
     * - hashtags 의 시·도 이름 중 "강원"이 있고, 시·도 이름이 NATIONWIDE_MIN 개 미만이면 강원.
     *   전국 공고는 hashtags 에 시·도 이름이 전부 붙어 나와서(실제 응답으로 확인) "강원이 들어 있다"만으로는 안 된다.
     */
    static boolean gangwon(JsonNode item) {
        String title = Parse.text(item, "pblancNm");
        if (title != null && title.startsWith("[강원]")) {
            return true;
        }
        String tags = Parse.text(item, "hashtags");
        if (tags == null) {
            return false;
        }
        List<String> regions = Arrays.stream(tags.split(","))
                .map(String::strip)
                .filter(REGIONS::contains)
                .distinct()
                .toList();
        return regions.contains("강원") && regions.size() < NATIONWIDE_MIN;
    }
}
