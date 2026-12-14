package kr.aicoschool.bid.collect.moef;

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
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 기획예산처 국고보조금 공모사업 (data.go.kr 15156853, MoefOpenAPI2025 / T_OPD_ASBS_PBNS_UNITY). e나라도움 대신.
 *
 * 실제 응답(2026-12-14)으로 확인한 것:
 * - 행은 공고 하나가 아니라 "수행기관(선정 기업)·내역사업" 단위다. 2026년 전체가 21만 행이라 통째로 받을 수 없다.
 * - 모든 값이 "<![CDATA[...]]>" 글자로 감싸여 온다 → 벗겨서 쓴다.
 * - pblanc_updt_dt(공고수정일시) 조건은 yyyyMMdd 한 날짜와 "같은" 행만 준다.
 *   → 구간의 날짜마다 그날 고쳐진 행을 받는다(usesWindow). 사업연도(bsnsyear)는 필수라 올해, 1~2월에는 작년도.
 * - 날짜 필드(PBLANC_BEGIN_DE·PBLANC_END_DE·RCEPT_END_DE)는 yyyyMMdd.
 *
 * 공고 키: PBLANC_POPUP_URL 안의 nttId(예 202600000570280400001B). 없으면 소관명+공고명+공고시작일의 SHA-256 앞 40자.
 *   같은 공고에 딸린 여러 행(선정 기업마다 한 행)은 한 건으로 합친다.
 * 강원 표시: 합친 행 중 하나라도 시도명(CTPRVN_NM)이 "강원"으로 시작하면. 시도명은 공고 지역이 아니라 수행기관 소재지일 수 있다 [미확인].
 * 금액: 첫 행의 SPORT_BGAMT(지원예산액). 행마다 같은 값인지(사업 전체 예산인지) [미확인].
 *
 * 호출 수: 1시간 구간이면 날짜 1~2개 × 연도 1~2개 × 보통 1쪽(하루 24~100번). 하루 한도 10,000번.
 */
@Component
public class MoefCollector implements SourceCollector {

    static final String BASE = "https://apis.data.go.kr/1051000/MoefOpenAPI2025/T_OPD_ASBS_PBNS_UNITY";
    private static final int ROWS = 100;
    private static final int MAX_PAGES = 50;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final Pattern NTT_ID = Pattern.compile("[?&]nttId=([^&]+)");

    private final RestClient http;
    private final JsonMapper json;
    private final BidProperties props;

    public MoefCollector(RestClient publicApiClient, JsonMapper json, BidProperties props) {
        this.http = publicApiClient;
        this.json = json;
        this.props = props;
    }

    @Override
    public Source source() {
        return Source.MOEF;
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
        List<JsonNode> rows = new ArrayList<>();
        for (LocalDate day : days(window)) {
            for (int year : years(day)) {
                for (int page = 1; page <= MAX_PAGES; page++) {
                    int pageNo = page;
                    String body = Retry.call("국고보조 공모 " + day + " " + year + "년 " + pageNo + "쪽",
                            () -> DataGoKr.get(http, uri(year, day, pageNo), "국고보조 공모"));
                    JsonNode res = parseResponse(body);
                    List<JsonNode> items = Parse.items(res.path("body").path("items"));
                    rows.addAll(items);
                    if (items.isEmpty() || page * ROWS >= res.path("body").path("totalCount").asInt(0)) {
                        break;
                    }
                }
            }
        }
        return toDrafts(rows);
    }

    /** 구간에 걸친 날짜들(서울 날짜, 양 끝 포함). */
    List<LocalDate> days(CollectWindow w) {
        LocalDate from = LocalDate.ofInstant(w.from(), props.zone());
        LocalDate to = LocalDate.ofInstant(w.to(), props.zone());
        List<LocalDate> out = new ArrayList<>();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            out.add(d);
        }
        return out;
    }

    /** 그 날짜의 사업연도, 1~2월이면 작년도. */
    static List<Integer> years(LocalDate day) {
        return day.getMonthValue() <= 2
                ? List.of(day.getYear(), day.getYear() - 1)
                : List.of(day.getYear());
    }

    URI uri(int year, LocalDate day, int page) {
        return UriComponentsBuilder.fromUriString(BASE)
                .queryParam("serviceKey", "{key}")
                .queryParam("resultType", "JSON")
                .queryParam("bsnsyear", year)
                .queryParam("pblanc_updt_dt", DAY.format(day))
                .queryParam("pageNo", page)
                .queryParam("numOfRows", ROWS)
                .encode()
                .buildAndExpand(Map.of("key", props.keys().dataGoKr()))
                .toUri();
    }

    JsonNode parseResponse(String body) {
        return DataGoKr.standard("국고보조 공모", json, body, List.of("00"));
    }

    /** 공고명이 없는 행은 빼고, 같은 공고의 행들을 한 건으로. */
    List<NoticeDraft> toDrafts(List<JsonNode> rows) {
        Map<String, JsonNode> first = new LinkedHashMap<>();
        Map<String, Boolean> gangwon = new LinkedHashMap<>();
        for (JsonNode row : rows) {
            if (text(row, "PBLANC_NM") == null) {
                continue;
            }
            String key = key(row);
            first.putIfAbsent(key, row);
            String sido = text(row, "CTPRVN_NM");
            gangwon.merge(key, sido != null && sido.startsWith("강원"), Boolean::logicalOr);
        }
        List<NoticeDraft> out = new ArrayList<>();
        first.forEach((key, row) -> out.add(toDraft(row, key, gangwon.get(key))));
        return out;
    }

    /** CDATA 표시를 벗긴 값. 빈 값은 null. */
    static String text(JsonNode row, String field) {
        String v = Parse.text(row, field);
        if (v == null) {
            return null;
        }
        if (v.startsWith("<![CDATA[") && v.endsWith("]]>")) {
            v = v.substring(9, v.length() - 3).strip();
        }
        return v.isEmpty() ? null : v;
    }

    static String key(JsonNode row) {
        String url = text(row, "PBLANC_POPUP_URL");
        if (url != null) {
            Matcher m = NTT_ID.matcher(url);
            if (m.find() && !m.group(1).isBlank()) {
                return m.group(1);
            }
        }
        String basis = text(row, "JRSD_NM") + "|" + text(row, "PBLANC_NM") + "|" + text(row, "PBLANC_BEGIN_DE");
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(basis.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash).substring(0, 40);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    NoticeDraft toDraft(JsonNode row, String key, boolean gangwon) {
        String deadline = text(row, "RCEPT_END_DE");
        if (deadline == null) {
            deadline = text(row, "PBLANC_END_DE");
        }
        String amount = text(row, "SPORT_BGAMT");
        if (amount == null) {
            amount = text(row, "GOVSUBY");
        }
        return new NoticeDraft(
                Source.MOEF,
                key,
                text(row, "PBLANC_NM"),
                text(row, "JRSD_NM"),
                null, // DLVPL_NM 은 공고마다가 아니라 선정 기업마다 다르다
                "국고보조 공모",
                null,
                Parse.instant(text(row, "PBLANC_BEGIN_DE"), props.zone()),
                Parse.deadline(deadline, props.zone()),
                text(row, "PBLANC_POPUP_URL"),
                Parse.amount(amount),
                row.toString(),
                gangwon ? List.of(Tags.GANGWON) : List.of());
    }
}
