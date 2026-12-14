package kr.aicoschool.bid.collect.detail;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 상세 쪽 글에서 접수 마감 시각을 찾는다(글 → Instant, 못 찾으면 null). 네트워크·DB 를 쓰지 않는 순수 함수.
 * - 접수·신청·모집·제출·마감이 들어간 줄만 본다. 사업기간·교육기간 같은 줄과 공고일은 보지 않는다.
 * - 기간("~", "부터 … 까지")이면 끝 날짜, 날짜 하나면 "까지"·"마감"이 붙거나 "~" 뒤에 있을 때만.
 *   "2026. 11. 17.부터 예산 소진 시까지"처럼 끝이 없으면 null.
 * - 연도가 없으면("~ 1월 6일") 같은 줄의 앞 날짜, 없으면 게시일의 연도. 게시일보다 앞이면 다음 해로.
 * - 시각이 없으면 그날 23:59:59 (Parse.deadline 과 같은 규칙). "17시", "18:00", "오후 6시" 를 읽는다.
 * - 게시일 하루 전 ~ 400일 뒤 밖이면 버린다. 확실하지 않으면 추측하지 않고 null.
 */
public final class DeadlineText {

    private static final Pattern KEY = Pattern.compile("접수|신청|모집|제출|마감");
    /** 접수 기간이 아닌 기간: 이것만 있고 접수 기간 말이 없으면 그 줄은 버린다. */
    private static final Pattern OTHER_PERIOD = Pattern.compile("(사업|협약|수행|연구|교육|지원|운영|행사|이용|활동|과제|계약)\\s*기간|공고일|발표일?|일\\s*시");
    private static final Pattern APPLY_PERIOD = Pattern.compile("(접수|신청|모집|제출)\\s*(\\(\\S+\\)\\s*)?(기간|기한|마감|일정)|마감");

    /** 날짜가 하나뿐일 때 마감으로 볼 수 있는 말 */
    private static final Pattern SINGLE_OK = Pattern.compile("마감|기한|까지");
    private static final String DOW = "(?:\\s*[(\\[]\\s*[월화수목금토일](?:요일)?\\s*[)\\]])?";
    private static final String TIME = "(?:[\\s,]*(오전|오후)?\\s*(\\d{1,2})\\s*(?::\\s*(\\d{2})|시(?:\\s*(\\d{1,2})\\s*분)?))?";
    /** 2026. 12. 22. / 2026-12-22 / 2026년 12월 22일 / 27년 1월 6일 / '27.1.6 */
    private static final Pattern FULL = Pattern.compile(
            "(?<![\\d.])(?:(\\d{4})|['’‘](\\d{2})|(\\d{2})(?=\\s*년))\\s*(?:년|[.\\-/])\\s*(\\d{1,2})\\s*(?:월|[.\\-/])\\s*(\\d{1,2})(?!\\d)\\s*(?:일|\\.)?"
                    + DOW + TIME);
    /** 연도 없는 날짜: 1월 6일 / (~ 뒤의) 1. 6. */
    private static final Pattern SHORT = Pattern.compile(
            "(?<![\\d.])(\\d{1,2})\\s*(?:월\\s*(\\d{1,2})\\s*일|\\.\\s*(\\d{1,2})(?!\\d)\\s*\\.?)" + DOW + TIME);

    private DeadlineText() {
    }

    /**
     * @param text   상세 쪽 글(줄 단위). 제목을 맨 끝 줄로 붙여도 된다
     * @param posted 게시일(연도 추정·범위 확인용). 모르면 오늘
     */
    public static Instant extract(String text, LocalDate posted, ZoneId zone) {
        if (text == null || posted == null) {
            return null;
        }
        String[] lines = normalize(text).split("\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (!KEY.matcher(line).find() || (OTHER_PERIOD.matcher(line).find() && !APPLY_PERIOD.matcher(line).find())) {
                continue;
            }
            LocalDateTime found = fromLine(line, posted);
            // "□ 신청기간" 처럼 머리만 있는 짧은 줄이면 바로 아래 두 줄까지 본다
            if (found == null && line.length() <= 30 && !FULL.matcher(line).find()) {
                for (int j = i + 1; j <= i + 2 && j < lines.length && found == null; j++) {
                    if (!KEY.matcher(lines[j]).find() || APPLY_PERIOD.matcher(lines[j]).find()) {
                        found = fromLine(lines[j], posted);
                    }
                }
            }
            if (found != null) {
                return found.atZone(zone).toInstant();
            }
        }
        return null;
    }

    static String normalize(String text) {
        return text.replace(' ', ' ').replace('　', ' ').replaceAll("[​﻿]", "")
                .replace('∼', '~').replace('〜', '~').replace('～', '~')
                .replaceAll("[ \t\r\f]+", " ");
    }

    private record Hit(int start, int end, LocalDateTime at, boolean hasYear) {
    }

    /** 한 줄에서 마감을 찾는다. 못 찾거나 애매하면 null. */
    static LocalDateTime fromLine(String line, LocalDate posted) {
        List<Hit> hits = new ArrayList<>();
        Matcher f = FULL.matcher(line);
        while (f.find()) {
            int year = f.group(1) != null ? Integer.parseInt(f.group(1))
                    : 2000 + Integer.parseInt(f.group(2) != null ? f.group(2) : f.group(3));
            Hit h = hit(f.start(), f.end(), year, f.group(4), f.group(5), f.group(6), f.group(7), f.group(8), f.group(9), true);
            if (h != null) {
                hits.add(h);
            }
        }
        Matcher s = SHORT.matcher(line);
        while (s.find()) {
            int at = s.start();
            if (hits.stream().anyMatch(h -> at >= h.start() && at < h.end())) {
                continue;
            }
            boolean korean = s.group(2) != null;
            // "1. 6." 꼴은 "~" 바로 뒤에서만 날짜로 본다(번호 매기기 "1. 2." 와 헷갈리지 않게)
            if (!korean && !line.substring(0, at).stripTrailing().endsWith("~")) {
                continue;
            }
            Hit h = hit(s.start(), s.end(), posted.getYear(), s.group(1), korean ? s.group(2) : s.group(3),
                    s.group(4), s.group(5), s.group(6), s.group(7), false);
            if (h != null) {
                hits.add(h);
            }
        }
        if (hits.isEmpty()) {
            return null;
        }
        hits.sort((a, b) -> Integer.compare(a.start(), b.start()));

        // 끝 날짜 고르기: "~" 뒤 첫 날짜 → 없으면 "까지·마감" 이 바로 붙은 날짜 → 날짜가 하나뿐이고 마감·기한·까지 가 있을 때만 그 날짜
        int tilde = line.indexOf('~');
        Hit end = null;
        Hit start = null;
        if (tilde >= 0) {
            for (Hit h : hits) {
                if (h.start() > tilde) {
                    end = h;
                    break;
                }
                start = h;
            }
        }
        if (end == null) {
            for (Hit h : hits) {
                String after = line.substring(h.end()).stripLeading();
                if (after.startsWith("까지") || after.startsWith("마감")) {
                    end = h;
                    break;
                }
            }
        }
        if (end == null) {
            int from = line.indexOf("부터");
            if (from >= 0) {
                Hit first = hits.getFirst();
                Hit last = hits.getLast();
                if (hits.size() >= 2 && first.end() <= from + 2 && last.start() > from) {
                    start = first;
                    end = last;
                } else {
                    return null; // "… 부터 예산 소진 시까지" 처럼 끝이 없는 기간
                }
            } else if (hits.size() == 1 && SINGLE_OK.matcher(line).find()) {
                end = hits.getFirst();
            } else {
                return null;
            }
        }

        LocalDateTime at = end.at();
        if (!end.hasYear()) {
            int year = start != null ? start.at().getYear() : posted.getYear();
            at = at.withYear(year);
            LocalDate floor = start != null ? start.at().toLocalDate() : posted;
            if (at.toLocalDate().isBefore(floor)) {
                at = at.plusYears(1);
            }
        }
        LocalDate d = at.toLocalDate();
        if (d.isBefore(posted.minusDays(1)) || d.isAfter(posted.plusDays(400))) {
            return null;
        }
        if (start != null && at.isBefore(start.at().toLocalDate().atStartOfDay())) {
            return null;
        }
        return at;
    }

    private static Hit hit(int start, int end, int year, String month, String day,
                           String ampm, String hour, String minute, String minuteKo, boolean hasYear) {
        try {
            int m = Integer.parseInt(month);
            int dd = Integer.parseInt(day);
            LocalDate date = LocalDate.of(year, m, dd);
            LocalTime time = LocalTime.of(23, 59, 59);
            if (hour != null) {
                int h = Integer.parseInt(hour);
                int min = minute != null ? Integer.parseInt(minute) : minuteKo != null ? Integer.parseInt(minuteKo) : 0;
                if ("오후".equals(ampm) && h < 12) {
                    h += 12;
                }
                if (h == 24 && min == 0) {
                    time = LocalTime.of(23, 59, 59);
                } else if (h <= 23 && min <= 59) {
                    time = LocalTime.of(h, min);
                }
            }
            return new Hit(start, end, LocalDateTime.of(date, time), hasYear);
        } catch (DateTimeException | NumberFormatException e) {
            return null;
        }
    }
}
