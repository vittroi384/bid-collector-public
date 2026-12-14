package kr.aicoschool.bid.calendar;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * iCalendar(RFC 5545) 글자 만들기. 구글·아웃룩·아이폰 달력에서 "가져오기"로 연다.
 * - 시각은 UTC(…Z), 우리 마감은 하루 종일(VALUE=DATE)
 * - 줄은 CRLF, 75바이트가 넘으면 접는다(한글은 3바이트라 글자 수가 아니라 바이트로 센다)
 */
final class Ics {

    private static final DateTimeFormatter UTC = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter DAY = DateTimeFormatter.BASIC_ISO_DATE;
    private static final Duration LENGTH = Duration.ofMinutes(30);

    private Ics() {
    }

    static String write(List<CalendarService.Event> events, Instant now) {
        StringBuilder sb = new StringBuilder();
        line(sb, "BEGIN:VCALENDAR");
        line(sb, "VERSION:2.0");
        line(sb, "PRODID:-//aicoschool//bid-collector//KO");
        line(sb, "CALSCALE:GREGORIAN");
        line(sb, "X-WR-CALNAME:" + text("아코스쿨 영업 일정"));
        for (CalendarService.Event e : events) {
            line(sb, "BEGIN:VEVENT");
            line(sb, "UID:bid-" + e.noticeId() + "-" + e.type().name().toLowerCase() + "@aicoschool-bid");
            line(sb, "DTSTAMP:" + UTC.format(now));
            if (e.allDay()) {
                line(sb, "DTSTART;VALUE=DATE:" + DAY.format(e.date()));
                line(sb, "DTEND;VALUE=DATE:" + DAY.format(e.date().plusDays(1)));
            } else {
                line(sb, "DTSTART:" + UTC.format(e.at()));
                line(sb, "DTEND:" + UTC.format(e.at().plus(LENGTH)));
            }
            line(sb, "SUMMARY:" + text("[" + e.typeLabel() + "] " + e.title()));
            if (e.place() != null) {
                line(sb, "LOCATION:" + text(e.place()));
            }
            String desc = (e.organization() == null ? "" : e.organization() + "\n")
                    + (e.dealStatusLabel() == null ? "" : "영업 단계: " + e.dealStatusLabel());
            if (!desc.isBlank()) {
                line(sb, "DESCRIPTION:" + text(desc.strip()));
            }
            line(sb, "END:VEVENT");
        }
        line(sb, "END:VCALENDAR");
        return sb.toString();
    }

    /** 글 값 안의 \ ; , 줄바꿈을 RFC 5545 대로 바꾼다. */
    static String text(String s) {
        return s.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace("\r\n", "\\n").replace("\n", "\\n");
    }

    /** 한 줄을 75바이트씩 접어서(이어지는 줄은 공백 하나로 시작) CRLF 로 끝낸다. 글자 중간에서 자르지 않는다. */
    static void line(StringBuilder sb, String s) {
        int bytes = 0;
        int limit = 75;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            int n = new String(Character.toChars(cp)).getBytes(StandardCharsets.UTF_8).length;
            if (bytes + n > limit) {
                sb.append("\r\n ");
                bytes = 1;
                limit = 75;
            }
            sb.appendCodePoint(cp);
            bytes += n;
            i += Character.charCount(cp);
        }
        sb.append("\r\n");
    }
}
