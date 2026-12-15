package kr.aicoschool.bid.collect.g2b;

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
import java.time.Duration;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * 조달청 나라장터 입찰공고 (data.go.kr 15129394, BidPublicInfoService02).
 * - 업무구분마다 오퍼레이션이 따로라 물품·용역·외자·기타를 각각 부른다(공사는 회사 범위 밖이라 뺌).
 * - 2026-11-10 부터 한 번에 최대 7일치만 조회. 실제로는 정확히 7일도 막혀 구간을 6일씩(MAX_SPAN) 잘라 부른다.
 * - 같은 공고번호는 차수(bidNtceOrd)가 달라도 한 줄: 가장 높은 차수(최신 정정본)만 남기고 '정정' 표시.
 *   영업팀 목록에 같은 공고가 등록·변경·취소로 여러 번 뜨지 않게(12-14 실제 수집에서 확인).
 * - 같은 구간에 검색조건 오퍼레이션(PPSSrch, 용역·물품)을 참가제한지역 42·51 로 한 번 더 불러,
 *   거기 나온 공고에 "강원제한" 표시를 붙인다. 강원도 옛 코드 42 와 새 코드 51 중 실제 공고가 어느 쪽을 쓰는지
 *   [미확인]이라 둘 다 부른다. 목록과 합칠 때는 공고 키당 한 건, 표시는 합집합.
 * - 계약 방식 표시(소액수의·고난도)와 GICA 표시는 G2bTagRules.
 * - 같은 구간의 면허제한(LicenseLimit02)·참가가능지역(PrtcptPsblRgn02)을 받아 원본에 _licenseLimits·_regions 로 붙인다
 *   → 자격 판정(company.Eligibility). 이 둘이 실패해도 공고 수집은 계속(판정만 빠짐).
 *
 * 호출 수 어림 (개발 키 한도: 오퍼레이션마다 하루 1,000번):
 *   1시간 수집 한 번의 구간은 약 2시간(겹침 60분 포함). 100건씩 받으므로
 *   목록 4개(물품·용역·외자·기타)는 오퍼레이션당 보통 1쪽, PPSSrch 2개는 지역코드 2개 × 보통 1쪽 = 2번.
 *   → 한 번에 약 6~8번, 하루 24번이면 오퍼레이션당 25~50번 안팎. 하루 공고 수는 [미확인]이라 어림값.
 *   첫 적재(7일)는 물품·용역이 수십 쪽 나올 수 있지만 그래도 1,000번 안.
 */
@Component
public class G2bCollector implements SourceCollector {

    static final String BASE = "https://apis.data.go.kr/1230000/ad/BidPublicInfoService02";
    static final Map<String, String> OPERATIONS = Map.of(
            "getBidPblancListInfoThng02", "물품",
            "getBidPblancListInfoServc02", "용역",
            "getBidPblancListInfoFrgcpt02", "외자",
            "getBidPblancListInfoEtc02", "기타");
    /** 강원 참가제한 조회용 검색조건 오퍼레이션 */
    static final Map<String, String> REGION_OPERATIONS = Map.of(
            "getBidPblancListInfoServcPPSSrch02", "용역",
            "getBidPblancListInfoThngPPSSrch02", "물품");
    static final String LICENSE_OP = "getBidPblancListInfoLicenseLimit02";
    static final String REGION_LIMIT_OP = "getBidPblancListInfoPrtcptPsblRgn02";
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(G2bCollector.class);
    /** 참가제한지역코드: 42 강원도(옛), 51 강원특별자치도 (참고문서 코드표) */
    static final List<String> GANGWON_REGION_CODES = List.of("42", "51");
    private static final int ROWS = 100;
    /**
     * 명세는 "7일 이내"지만 실제로는 정확히 7일(12-07 02:22 ~ 12-14 02:21)도 07 '입력범위값 초과'로 막힌다(12-14 확인).
     * 날짜 수로 세는 것으로 보여 6일씩 자른다.
     */
    static final Duration MAX_SPAN = Duration.ofDays(6);

    private final RestClient http;
    private final JsonMapper json;
    private final BidProperties props;

    public G2bCollector(RestClient publicApiClient, JsonMapper json, BidProperties props) {
        this.http = publicApiClient;
        this.json = json;
        this.props = props;
    }

    @Override
    public Source source() {
        return Source.G2B;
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
        for (CollectWindow part : window.split(MAX_SPAN)) {
            Limits limits = limits(part);
            for (var op : OPERATIONS.entrySet()) {
                for (JsonNode item : fetchAll(op.getKey(), op.getValue(), part, null)) {
                    out.add(toDraft(limits.attach(item), op.getValue()));
                }
            }
            for (var op : REGION_OPERATIONS.entrySet()) {
                for (String region : GANGWON_REGION_CODES) {
                    for (JsonNode item : fetchAll(op.getKey(), op.getValue(), part, region)) {
                        out.add(withTag(toDraft(limits.attach(item), op.getValue()), Tags.GANGWON_ONLY));
                    }
                }
            }
        }
        return merge(out);
    }

    /** 공고번호+차수별 면허 제한·참가 가능 지역. */
    record Limits(Map<String, List<JsonNode>> licenses, Map<String, List<String>> regions) {

        static String key(JsonNode item) {
            return Parse.text(item, "bidNtceNo") + "|" + Parse.text(item, "bidNtceOrd");
        }

        JsonNode attach(JsonNode item) {
            if (!(item instanceof tools.jackson.databind.node.ObjectNode o)) {
                return item;
            }
            List<JsonNode> ls = licenses.get(key(item));
            List<String> rs = regions.get(key(item));
            if (ls != null) {
                var arr = o.putArray("_licenseLimits");
                for (JsonNode l : ls) {
                    arr.addObject().put("group", Parse.text(l, "lmtGrpNo") == null ? "1" : Parse.text(l, "lmtGrpNo"))
                            .put("name", Parse.text(l, "lcnsLmtNm"));
                }
            }
            if (rs != null) {
                var arr = o.putArray("_regions");
                rs.forEach(arr::add);
            }
            return o;
        }
    }

    Limits limits(CollectWindow part) {
        Map<String, List<JsonNode>> lic = new java.util.HashMap<>();
        Map<String, List<String>> rgn = new java.util.HashMap<>();
        try {
            for (JsonNode l : fetchAll(LICENSE_OP, "면허제한", part, null)) {
                if (Parse.text(l, "lcnsLmtNm") != null) {
                    lic.computeIfAbsent(Limits.key(l), k -> new ArrayList<>()).add(l);
                }
            }
            for (JsonNode r : fetchAll(REGION_LIMIT_OP, "참가가능지역", part, null)) {
                String name = Parse.text(r, "prtcptPsblRgnNm");
                if (name != null) {
                    List<String> list = rgn.computeIfAbsent(Limits.key(r), k -> new ArrayList<>());
                    if (!list.contains(name)) list.add(name);
                }
            }
        } catch (RuntimeException e) {
            log.warn("나라장터 면허·지역 제한을 못 받아 이번 구간은 자격 판정 없이 저장: {}", e.getMessage());
        }
        return new Limits(lic, rgn);
    }

    private List<JsonNode> fetchAll(String operation, String division, CollectWindow part, String region) {
        List<JsonNode> out = new ArrayList<>();
        String label = "나라장터 " + division + (region == null ? "" : " 지역" + region);
        int page = 1;
        while (true) {
            int pageNo = page;
            String body = Retry.call(label + " " + pageNo + "쪽",
                    () -> DataGoKr.get(http, uri(operation, part, pageNo, region), "나라장터"));
            JsonNode res = parseResponse(body);
            List<JsonNode> items = Parse.items(res.path("body").path("items"));
            out.addAll(items);
            int total = res.path("body").path("totalCount").asInt(0);
            if (items.isEmpty() || page * ROWS >= total) {
                return out;
            }
            page++;
        }
    }

    /**
     * 공고번호당 한 건으로. 내용은 차수가 가장 높은 것(같으면 나중에 온 것),
     * 취소·정정 표시는 그 최신본 기준, 나머지 표시(강원제한 등)는 합집합.
     * 차수가 두 개 이상 보였으면 '정정'.
     */
    static List<NoticeDraft> merge(List<NoticeDraft> drafts) {
        Map<String, NoticeDraft> byKey = new LinkedHashMap<>();
        for (NoticeDraft d : drafts) {
            byKey.merge(d.sourceKey(), d, (a, b) -> {
                NoticeDraft latest = ord(b) >= ord(a) ? b : a;
                LinkedHashSet<String> tags = new LinkedHashSet<>(latest.tags());
                for (String t : a.tags()) {
                    if (!STATUS_TAGS.contains(t)) tags.add(t);
                }
                for (String t : b.tags()) {
                    if (!STATUS_TAGS.contains(t)) tags.add(t);
                }
                if (ord(a) != ord(b)) {
                    tags.add(Tags.AMENDED);
                }
                return withTags(latest, new ArrayList<>(tags));
            });
        }
        return new ArrayList<>(byKey.values());
    }

    private static final List<String> STATUS_TAGS = List.of(Tags.CANCELED, Tags.AMENDED);
    private static final java.util.regex.Pattern ORD = java.util.regex.Pattern.compile("\"bidNtceOrd\"\\s*:\\s*\"(\\d+)\"");

    /** 원본에서 차수를 읽는다(없으면 0). */
    static int ord(NoticeDraft d) {
        java.util.regex.Matcher m = ORD.matcher(d.raw());
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    private static NoticeDraft withTag(NoticeDraft d, String tag) {
        if (d.tags().contains(tag)) {
            return d;
        }
        List<String> tags = new ArrayList<>(d.tags());
        tags.add(tag);
        return withTags(d, tags);
    }

    private static NoticeDraft withTags(NoticeDraft d, List<String> tags) {
        return new NoticeDraft(d.source(), d.sourceKey(), d.title(), d.organization(), d.demandOrg(), d.kind(),
                d.region(), d.postedAt(), d.deadlineAt(), d.detailUrl(), d.amount(), d.raw(), tags);
    }

    URI uri(String operation, CollectWindow w, int page) {
        return uri(operation, w, page, null);
    }

    /**
     * 키는 반드시 "값"으로 넣어 완전히 인코딩한다. data.go.kr 키에는 + / = 가 들어 있는데,
     * + 를 그대로 보내면 서버가 공백으로 읽어 "등록되지 않은 키" 오류가 난다.
     * region 이 있으면 PPSSrch 의 참가제한지역코드(prtcptLmtRgnCd)로 넣는다.
     */
    URI uri(String operation, CollectWindow w, int page, String region) {
        DateTimeFormatter f = DateTimeFormatter.ofPattern("yyyyMMddHHmm").withZone(props.zone());
        UriComponentsBuilder b = UriComponentsBuilder.fromUriString(BASE + "/" + operation)
                .queryParam("serviceKey", "{key}")
                .queryParam("type", "json")
                .queryParam("inqryDiv", 1)
                .queryParam("inqryBgnDt", f.format(w.from()))
                .queryParam("inqryEndDt", f.format(w.to()))
                .queryParam("pageNo", page)
                .queryParam("numOfRows", ROWS);
        if (region != null) {
            b.queryParam("prtcptLmtRgnCd", region);
        }
        return b.encode()
                .buildAndExpand(Map.of("key", props.keys().dataGoKr()))
                .toUri();
    }

    /** 정상은 JSON. 키 오류·한도 초과는 게이트웨이가 XML 이나 JSON(OpenAPI_ServiceResponse)으로 준다 → DataGoKr. */
    JsonNode parseResponse(String body) {
        return DataGoKr.standard("나라장터", json, body, List.of("00"));
    }

    private static String regions(JsonNode item) {
        List<String> out = new ArrayList<>();
        for (JsonNode r : item.path("_regions")) {
            out.add(r.asString());
        }
        return out.isEmpty() ? null : String.join(", ", out);
    }

    NoticeDraft toDraft(JsonNode item, String division) {
        String no = Parse.text(item, "bidNtceNo");
        String ord = Parse.text(item, "bidNtceOrd");
        String kind = Parse.text(item, "ntceKindNm");
        String amount = Parse.text(item, "presmptPrce");
        if (amount == null) {
            amount = Parse.text(item, "asignBdgtAmt");
        }
        String url = Parse.text(item, "bidNtceDtlUrl");
        if (url == null) {
            url = Parse.text(item, "bidNtceUrl");
        }
        List<String> tags = new ArrayList<>(G2bTagRules.tags(item));
        if (kind != null && kind.contains("취소")) {
            tags.add(Tags.CANCELED);
        } else if ((kind != null && (kind.contains("변경") || kind.contains("정정"))) || (ord != null && !ord.matches("0+"))) {
            tags.add(Tags.AMENDED);
        }
        return new NoticeDraft(
                Source.G2B,
                no,
                Parse.text(item, "bidNtceNm"),
                Parse.text(item, "ntceInsttNm"),
                Parse.text(item, "dminsttNm"),
                kind == null ? division : division + " · " + kind,
                regions(item), // 참가 가능 지역(별도 오퍼레이션에서 받아 붙인 것)
                Parse.instant(Parse.text(item, "bidNtceDt"), props.zone()),
                Parse.deadline(Parse.text(item, "bidClseDt"), props.zone()),
                url,
                Parse.amount(amount),
                item.toString(),
                tags);
    }
}
