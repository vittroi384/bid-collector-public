package kr.aicoschool.bid.calendar;

import kr.aicoschool.bid.config.BidProperties;
import kr.aicoschool.bid.deal.DealStatus;
import kr.aicoschool.bid.notice.Relevance;
import kr.aicoschool.bid.notice.Source;
import kr.aicoschool.bid.notice.Tags;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.sql.Timestamp;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.*;

/**
 * 일정 달력에 올릴 날짜들.
 * - 영업 중(관심·검토중·제출)인 공고: 공고 마감, 현장설명회, 입찰참가자격 등록 마감, PQ 서류 마감, 우리 내부 마감
 * - "관련 공고 마감도 보기"(all): 영업 안 하는 우리 회사 관련 공고(notice.Relevance)의 마감도(하루에 몇 건까지만 + 그날 전체 수)
 * 나라장터 원본(raw)의 날짜 필드 이름은 실제 수집 데이터(12-14, 9,561건)에서 확인했다:
 * dcmtgOprtnDt(현장설명 일시, 48건)·dcmtgOprtnPlce(장소), bidQlfctRgstDt(참가자격 등록 마감), pqApplDocRcptDt(PQ 신청서 접수).
 */
@Service
public class CalendarService {

    public enum Type {
        DEADLINE("공고 마감"), SITE_VISIT("현장설명회"), QUALIFY("참가자격 등록 마감"), PQ("PQ 서류 마감"), DUE("우리 마감");

        private final String label;

        Type(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** at 은 시각이 있는 일정, allDay 면 date 만 본다(우리 마감). pipeline=false 는 "전체 공고"에서 온 것. */
    public record Event(Type type, String typeLabel, Instant at, LocalDate date, boolean allDay, long noticeId, String title,
                        String organization, String place, DealStatus dealStatus, String dealStatusLabel, String assigneeName,
                        boolean pipeline) {
    }

    public record Month(List<Event> events, Map<LocalDate, Integer> otherDeadlines, int perDayCap) {
    }

    /** 전체 공고 모드에서 하루에 보여 줄 최대 건수(나머지는 "+N"). */
    static final int PER_DAY = 6;
    private static final List<String> ACTIVE = List.of("INTEREST", "REVIEW", "SUBMITTED");
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final DateTimeFormatter G2B_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm[:ss]");

    private final NamedParameterJdbcTemplate jdbc;
    private final ZoneId zone;

    public CalendarService(NamedParameterJdbcTemplate jdbc, BidProperties props) {
        this.jdbc = jdbc;
        this.zone = props.zone();
    }

    /** [from, to] 날짜(한국 날짜, 양끝 포함)의 일정. assignee 가 있으면 그 사람이 맡은 영업만. */
    public Month month(LocalDate from, LocalDate to, Long assignee, boolean all) {
        Instant start = from.atStartOfDay(zone).toInstant();
        Instant end = to.plusDays(1).atStartOfDay(zone).toInstant();
        List<Event> events = new ArrayList<>(pipeline(assignee, from, to, start, end));
        Map<LocalDate, Integer> others = new TreeMap<>();
        if (all) {
            events.addAll(others(start, end, others));
        }
        events.sort(ORDER);
        return new Month(events, others, PER_DAY);
    }

    /** .ics 용: 이 사람이 맡은 영업의 일정, since 뒤 전부. */
    public List<Event> mine(long assignee, Instant since) {
        LocalDate from = LocalDate.ofInstant(since, zone);
        List<Event> events = new ArrayList<>(pipeline(assignee, from, LocalDate.of(9999, 1, 1), since, Instant.parse("9999-01-01T00:00:00Z")));
        events.sort(ORDER);
        return events;
    }

    private static final Comparator<Event> ORDER = Comparator.comparing(Event::date)
            .thenComparing(Event::allDay, Comparator.reverseOrder())   // 하루 종일(우리 마감)을 그날 맨 위에
            .thenComparing(Event::at, Comparator.nullsFirst(Comparator.naturalOrder()))
            .thenComparing(Event::pipeline, Comparator.reverseOrder())
            .thenComparingLong(Event::noticeId);

    private List<Event> pipeline(Long assignee, LocalDate from, LocalDate to, Instant start, Instant end) {
        var p = new MapSqlParameterSource("active", ACTIVE);
        String mine = "";
        if (assignee != null) {
            mine = " and d.assignee_id = :me";
            p.addValue("me", assignee);
        }
        List<Event> out = new ArrayList<>();
        jdbc.query("""
                select n.id, n.source, n.title, n.organization, n.deadline_at, d.due_date, d.status, u.display_name,
                       case when n.source = 'G2B' then n.raw end as raw
                from deal d join notice n on n.id = d.notice_id left join app_user u on u.id = d.assignee_id
                where d.status in (:active)""" + mine, p, rs -> {
            long id = rs.getLong("id");
            String title = rs.getString("title");
            String org = rs.getString("organization");
            DealStatus status = DealStatus.valueOf(rs.getString("status"));
            String who = rs.getString("display_name");
            Instant deadline = ts(rs.getTimestamp("deadline_at"));
            LocalDate due = rs.getObject("due_date", LocalDate.class);
            java.util.function.BiConsumer<Type, Instant> timed = (type, at) -> {
                if (at != null && !at.isBefore(start) && at.isBefore(end)) {
                    out.add(new Event(type, type.label(), at, LocalDate.ofInstant(at, zone), false, id, title, org,
                            null, status, status.label(), who, true));
                }
            };
            timed.accept(Type.DEADLINE, deadline);
            if (due != null && !due.isBefore(from) && !due.isAfter(to)) {
                out.add(new Event(Type.DUE, Type.DUE.label(), null, due, true, id, title, org, null, status, status.label(), who, true));
            }
            if (Source.G2B.name().equals(rs.getString("source"))) {
                JsonNode raw = parse(rs.getString("raw"));
                Instant site = g2bTime(raw, "dcmtgOprtnDt");
                if (site != null && !site.isBefore(start) && site.isBefore(end)) {
                    String place = text(raw, "dcmtgOprtnPlce");
                    out.add(new Event(Type.SITE_VISIT, Type.SITE_VISIT.label(), site, LocalDate.ofInstant(site, zone), false,
                            id, title, org, place, status, status.label(), who, true));
                }
                // 공고 마감과 같은 시각이면 같은 일정이 두 번 보이니 뺀다
                Instant qual = g2bTime(raw, "bidQlfctRgstDt");
                if (qual != null && !qual.equals(deadline)) {
                    timed.accept(Type.QUALIFY, qual);
                }
                Instant pq = g2bTime(raw, "pqApplDocRcptDt");
                if (pq != null && !pq.equals(deadline)) {
                    timed.accept(Type.PQ, pq);
                }
            }
        });
        return out;
    }

    /** 영업 안 하는 관련 공고의 마감. 하루마다 강원제한·소액수의 먼저 PER_DAY 건, 그날 전체 수는 counts 에. */
    private List<Event> others(Instant start, Instant end, Map<LocalDate, Integer> counts) {
        var p = new MapSqlParameterSource("start", Timestamp.from(start)).addValue("end", Timestamp.from(end))
                .addValue("zone", zone.getId()).addValue("canceled", Tags.CANCELED)
                .addValue("gw", Tags.GANGWON_ONLY).addValue("small", Tags.SMALL_CONTRACT).addValue("cap", PER_DAY);
        List<Event> out = new ArrayList<>();
        jdbc.query("""
                select * from (
                  select n.id, n.title, n.organization, n.deadline_at,
                         (n.deadline_at at time zone :zone)::date as day,
                         row_number() over (partition by (n.deadline_at at time zone :zone)::date
                                            order by (:gw = any(n.tags)) desc, (:small = any(n.tags)) desc, n.deadline_at, n.id) as rn,
                         count(*) over (partition by (n.deadline_at at time zone :zone)::date) as cnt
                  from notice n left join deal d on d.notice_id = n.id
                  where {relevant} and not (:canceled = any(n.tags)) and d.id is null
                    and n.deadline_at >= :start and n.deadline_at < :end
                ) x where rn <= :cap
                """.replace("{relevant}", Relevance.SQL), p, rs -> {
            Instant at = ts(rs.getTimestamp("deadline_at"));
            LocalDate day = rs.getObject("day", LocalDate.class);
            counts.put(day, rs.getInt("cnt"));
            out.add(new Event(Type.DEADLINE, Type.DEADLINE.label(), at, day, false, rs.getLong("id"), rs.getString("title"),
                    rs.getString("organization"), null, null, null, null, false));
        });
        return out;
    }

    private static JsonNode parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return JSON.readTree(raw);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String text(JsonNode node, String key) {
        JsonNode v = node == null ? null : node.get(key);
        if (v == null || !v.isString() || v.asString().isBlank()) {
            return null;
        }
        return v.asString().strip();
    }

    /** 나라장터 날짜 글자("2026-12-11 14:00:00" 또는 초 없이). 비었거나 모양이 다르면 null. */
    Instant g2bTime(JsonNode raw, String key) {
        String s = text(raw, key);
        if (s == null) {
            return null;
        }
        try {
            return LocalDateTime.parse(s, G2B_TIME).atZone(zone).toInstant();
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static Instant ts(Timestamp t) {
        return t == null ? null : t.toInstant();
    }
}
