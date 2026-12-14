package kr.aicoschool.bid.collect;

import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 출처마다 다른 날짜·금액·목록 모양을 푸는 도구. */
public final class Parse {

    private static final Pattern DATE = Pattern.compile("(\\d{4})[-./]?(\\d{2})[-./]?(\\d{2})(?:[ T]?(\\d{2}):?(\\d{2})(?::?(\\d{2}))?)?");

    private Parse() {
    }

    /** 빈 문자열은 null 로. 공공 API 는 값이 없을 때 ""를 자주 준다. */
    public static String text(JsonNode node, String field) {
        JsonNode v = node.path(field);
        if (v.isMissingNode() || v.isNull()) {
            return null;
        }
        String s = v.asString().strip();
        return s.isEmpty() ? null : s;
    }

    /** "2025-07-01 06:23:47", "202507010623", "20250701", "2025.07.01" 모두 받는다. 날짜만 있으면 그날 0시. */
    public static Instant instant(String s, ZoneId zone) {
        return parse(s, zone, false);
    }

    /** 마감일용: 날짜만 있으면 그날 23:59:59 로 본다(그날까지 낼 수 있으니까). */
    public static Instant deadline(String s, ZoneId zone) {
        return parse(s, zone, true);
    }

    /** "2025-01-02 ~ 2025-01-31" 처럼 기간 하나에 날짜가 여럿이면 마지막 날짜를 마감으로. */
    public static Instant lastDateAsDeadline(String s, ZoneId zone) {
        if (s == null) {
            return null;
        }
        Matcher m = DATE.matcher(s);
        String last = null;
        while (m.find()) {
            last = m.group();
        }
        return last == null ? null : deadline(last, zone);
    }

    private static Instant parse(String s, ZoneId zone, boolean endOfDay) {
        if (s == null) {
            return null;
        }
        Matcher m = DATE.matcher(s.strip());
        if (!m.find()) {
            return null;
        }
        LocalDate date = LocalDate.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)));
        LocalTime time;
        if (m.group(4) != null) {
            time = LocalTime.of(Integer.parseInt(m.group(4)), Integer.parseInt(m.group(5)),
                    m.group(6) == null ? 0 : Integer.parseInt(m.group(6)));
        } else {
            time = endOfDay ? LocalTime.of(23, 59, 59) : LocalTime.MIDNIGHT;
        }
        return LocalDateTime.of(date, time).atZone(zone).toInstant();
    }

    /** "123000000", "123,000,000", "1.23E8" 같은 값 → 원 단위 long. 0 이거나 못 읽으면 null. */
    public static Long amount(String s) {
        if (s == null) {
            return null;
        }
        try {
            long v = new java.math.BigDecimal(s.replace(",", "").strip()).longValue();
            return v > 0 ? v : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** data.go.kr 응답의 items 는 [..] 일 때도, {item:[..]} 일 때도, 한 건이면 {item:{..}} 일 때도 있다. */
    public static List<JsonNode> items(JsonNode items) {
        List<JsonNode> out = new ArrayList<>();
        JsonNode list = items.has("item") ? items.path("item") : items;
        if (list.isArray()) {
            list.forEach(out::add);
        } else if (list.isObject()) {
            out.add(list);
        }
        return out;
    }

    /** "www.kocca.kr/..." 처럼 스킴이 없거나 "/web/..." 처럼 상대 경로인 주소를 완전한 주소로. */
    public static String url(String s, String origin) {
        if (s == null) {
            return null;
        }
        if (s.startsWith("http://") || s.startsWith("https://")) {
            return s;
        }
        if (s.startsWith("/")) {
            return origin + s;
        }
        return "https://" + s;
    }
}
