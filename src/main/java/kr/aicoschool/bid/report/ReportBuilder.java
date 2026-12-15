package kr.aicoschool.bid.report;

import kr.aicoschool.bid.config.BidProperties;
import kr.aicoschool.bid.notice.Relevance;
import kr.aicoschool.bid.notice.Source;
import kr.aicoschool.bid.notice.Tags;
import kr.aicoschool.bid.saved.ListFilter;
import kr.aicoschool.bid.web.NoticeQuery;
import kr.aicoschool.bid.web.RecommendationScore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Array;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.text.NumberFormat;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.*;

/**
 * 메일 보고 내용(HTML). 일일: 지난 24시간 새 관련 공고(추천순), 3일 안 마감인 진행 중 영업, 저장 검색 새 공고, 수집 문제.
 * 월간: 지난달 새 관련 공고·관심·제출·수주·탈락·수주율·수주 금액과 사람별 표.
 * 메일 프로그램(Gmail·Outlook)이 CSS 파일을 못 읽으니 모양은 모두 style 속성으로.
 */
@Service
public class ReportBuilder {

    public record Report(String subject, String html) {
    }

    record NoticeRow(long id, String title, String org, String source, Instant deadline, Long amount, int score,
                     List<String> reasons, List<String> tags) {
    }

    record DealRow(long noticeId, String title, String status, String assignee, Instant deadline) {
    }

    record SavedRow(String user, String name, long count) {
    }

    static final int TOP = 15;

    private final JdbcTemplate jdbc;
    private final NoticeQuery query;
    private final ZoneId zone;
    private final String publicUrl;
    private final JsonMapper json = JsonMapper.builder().build();

    public ReportBuilder(JdbcTemplate jdbc, NoticeQuery query, BidProperties props,
                         @Value("${bid.report.public-url:https://bid.example.com}") String publicUrl) {
        this.jdbc = jdbc;
        this.query = query;
        this.zone = props.zone();
        this.publicUrl = publicUrl.endsWith("/") ? publicUrl.substring(0, publicUrl.length() - 1) : publicUrl;
    }

    // ---------- 일일 ----------

    public Report daily(Instant now) {
        Instant since = now.minus(Duration.ofHours(24));
        List<NoticeRow> fresh = jdbc.query("""
                select n.id, n.title, n.organization, n.source, n.deadline_at, n.amount, n.tags, n.categories from notice n
                where n.first_seen_at > ? and """ + Relevance.SQL + """
                 and not (n.tags && array['취소']::text[]) and (n.deadline_at is null or n.deadline_at > ?)""",
                (rs, i) -> {
                    List<String> tags = strings(rs.getArray(7));
                    Instant dl = ts(rs.getTimestamp(5));
                    var sc = RecommendationScore.of(tags, strings(rs.getArray(8)), dl, now);
                    return new NoticeRow(rs.getLong(1), rs.getString(2), rs.getString(3), Source.valueOf(rs.getString(4)).label(),
                            dl, (Long) rs.getObject(6), sc.points(), sc.reasons(), tags);
                }, Timestamp.from(since), Timestamp.from(now));
        fresh = new ArrayList<>(fresh);
        fresh.sort(Comparator.comparingInt(NoticeRow::score).reversed()
                .thenComparing(NoticeRow::deadline, Comparator.nullsLast(Comparator.naturalOrder())));

        List<DealRow> due = jdbc.query("""
                select n.id, n.title, d.status, u.display_name,
                       least(n.deadline_at, (d.due_date + time '18:00') at time zone ?) as dl
                from deal d join notice n on n.id = d.notice_id left join app_user u on u.id = d.assignee_id
                where d.status in ('INTEREST', 'REVIEW')
                  and least(n.deadline_at, (d.due_date + time '18:00') at time zone ?) between ? and ?
                order by dl""",
                (rs, i) -> new DealRow(rs.getLong(1), rs.getString(2), kr.aicoschool.bid.deal.DealStatus.valueOf(rs.getString(3)).label(),
                        rs.getString(4), ts(rs.getTimestamp(5))),
                zone.getId(), zone.getId(), Timestamp.from(now), Timestamp.from(now.plus(Duration.ofDays(3))));

        List<SavedRow> saved = new ArrayList<>();
        LocalDate today = LocalDate.ofInstant(now, zone);
        jdbc.query("select u.display_name, s.name, s.filters, s.user_id from saved_search s join app_user u on u.id = s.user_id and u.active order by u.display_name, s.name",
                rs -> {
                    ListFilter f;
                    try {
                        f = json.readValue(rs.getString(3), ListFilter.class);
                    } catch (RuntimeException e) {
                        return;
                    }
                    long c = query.countSeenAfter(f.toQuery(today, 0, 1), f.isMine() ? rs.getLong(4) : null, since);
                    if (c > 0) {
                        saved.add(new SavedRow(rs.getString(1), rs.getString(2), c));
                    }
                });

        List<String> problems = jdbc.query("""
                select r.source, r.message from collection_run r
                where r.status = 'FAILED' and r.started_at > ?
                  and not exists (select 1 from collection_run s where s.source = r.source and s.status = 'SUCCESS' and s.started_at > r.started_at)
                  and r.id = (select max(x.id) from collection_run x where x.source = r.source and x.status = 'FAILED')""",
                (rs, i) -> Source.valueOf(rs.getString(1)).label() + ": " + Objects.toString(rs.getString(2), "실패"), Timestamp.from(since));

        return new Report("[입찰공고] " + date(today) + " 일일 보고 · 새 관련 공고 " + fresh.size() + "건",
                dailyHtml(today, fresh, due, saved, problems));
    }

    String dailyHtml(LocalDate day, List<NoticeRow> fresh, List<DealRow> due, List<SavedRow> saved, List<String> problems) {
        StringBuilder b = new StringBuilder();
        open(b, "일일 보고", date(day));
        tiles(b, new String[][]{{"새 관련 공고", fresh.size() + "건"}, {"3일 안 마감 진행 건", due.size() + "건"},
                {"저장 검색 새 공고", saved.stream().mapToLong(SavedRow::count).sum() + "건"}, {"수집 문제", problems.size() + "곳"}});

        section(b, "새 관련 공고 (추천순" + (fresh.size() > TOP ? ", 위 " + TOP + "건" : "") + ")");
        if (fresh.isEmpty()) {
            empty(b, "지난 24시간 동안 새로 들어온 관련 공고가 없어요.");
        }
        for (NoticeRow n : fresh.subList(0, Math.min(TOP, fresh.size()))) {
            b.append("<div style=\"padding:12px 0;border-bottom:1px solid #eef0f3\">")
                    .append("<a href=\"").append(esc(publicUrl + "/#/notice/" + n.id())).append("\" style=\"color:#191f28;font-weight:600;font-size:15px;text-decoration:none\">")
                    .append(esc(n.title())).append("</a>");
            b.append("<div style=\"color:#6b7684;font-size:13px;margin-top:4px\">").append(esc(n.org())).append(" · ").append(esc(n.source()))
                    .append(" · 마감 ").append(esc(when(n.deadline()))).append(n.amount() == null ? "" : " · " + won(n.amount())).append("</div>");
            b.append("<div style=\"margin-top:6px\">");
            for (String t : n.tags()) {
                if (t.equals(Tags.ELIGIBLE) || t.equals(Tags.INELIGIBLE) || t.equals(Tags.LICENSE_CHECK)) {
                    chip(b, t, t.equals(Tags.INELIGIBLE) ? "#fdecee" : "#e8f3ff", t.equals(Tags.INELIGIBLE) ? "#d22030" : "#1b64da");
                }
            }
            for (String r : n.reasons()) {
                chip(b, r, "#f2f4f6", "#4e5968");
            }
            b.append("</div></div>");
        }

        section(b, "3일 안에 마감되는 진행 중 영업");
        if (due.isEmpty()) {
            empty(b, "3일 안에 마감되는 관심·검토중 건이 없어요.");
        } else {
            table(b, new String[]{"공고", "단계", "담당", "마감"}, due.stream().map(d -> new String[]{
                    link(publicUrl + "/#/notice/" + d.noticeId(), d.title()), esc(d.status()), esc(Objects.toString(d.assignee(), "-")), esc(when(d.deadline()))}).toList());
        }

        if (!saved.isEmpty()) {
            section(b, "저장 검색 새 공고");
            table(b, new String[]{"사람", "저장 검색", "새 공고"}, saved.stream().map(s -> new String[]{
                    esc(s.user()), esc(s.name()), s.count() + "건"}).toList());
        }
        if (!problems.isEmpty()) {
            section(b, "수집 문제");
            for (String p : problems) {
                b.append("<div style=\"color:#d22030;font-size:14px;padding:4px 0\">").append(esc(p)).append("</div>");
            }
        }
        close(b);
        return b.toString();
    }

    // ---------- 월간 ----------

    record UserRow(String name, long created, long submitted, long won) {
    }

    public Report monthly(YearMonth ym) {
        Timestamp from = Timestamp.from(ym.atDay(1).atStartOfDay(zone).toInstant());
        Timestamp to = Timestamp.from(ym.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant());
        long fresh = count("select count(*) from notice n where n.first_seen_at >= ? and n.first_seen_at < ? and " + Relevance.SQL, from, to);
        long created = count("select count(*) from deal where created_at >= ? and created_at < ?", from, to);
        long submitted = moved("SUBMITTED", from, to);
        long won = moved("WON", from, to);
        long lost = moved("LOST", from, to);
        long dropped = moved("DROPPED", from, to);
        Long wonAmount = jdbc.queryForObject("""
                select coalesce(sum(d.bid_amount), 0) from deal d where d.status = 'WON'
                  and exists (select 1 from deal_status_history h where h.deal_id = d.id and h.to_status = 'WON' and h.changed_at >= ? and h.changed_at < ?)""",
                Long.class, from, to);
        List<UserRow> users = jdbc.query("""
                select u.display_name,
                  (select count(*) from deal d where d.assignee_id = u.id and d.created_at >= ? and d.created_at < ?),
                  (select count(*) from deal_status_history h join deal d on d.id = h.deal_id where d.assignee_id = u.id and h.to_status = 'SUBMITTED' and h.changed_at >= ? and h.changed_at < ?),
                  (select count(*) from deal_status_history h join deal d on d.id = h.deal_id where d.assignee_id = u.id and h.to_status = 'WON' and h.changed_at >= ? and h.changed_at < ?)
                from app_user u where u.active order by u.display_name""",
                (rs, i) -> new UserRow(rs.getString(1), rs.getLong(2), rs.getLong(3), rs.getLong(4)),
                from, to, from, to, from, to);
        String rate = won + lost == 0 ? "-" : Math.round(100.0 * won / (won + lost)) + "%";

        StringBuilder b = new StringBuilder();
        String title = ym.getYear() + "년 " + ym.getMonthValue() + "월";
        open(b, "월간 영업 보고", title);
        tiles(b, new String[][]{{"새 관련 공고", fresh + "건"}, {"관심 등록", created + "건"}, {"제출", submitted + "건"}, {"수주", won + "건"}});
        section(b, "결과");
        table(b, new String[]{"항목", "값"}, List.of(
                new String[]{"수주 / 탈락 / 포기", won + " / " + lost + " / " + dropped},
                new String[]{"수주율 (수주 ÷ (수주+탈락))", rate},
                new String[]{"수주 금액 (써 낸 금액 합)", won(wonAmount == null ? 0 : wonAmount)}));
        section(b, "사람별");
        List<UserRow> active = users.stream().filter(u -> u.created() + u.submitted() + u.won() > 0).toList();
        if (active.isEmpty()) {
            empty(b, "이번 달 담당으로 진행한 건이 없어요.");
        } else {
            table(b, new String[]{"담당", "관심 등록", "제출", "수주"}, active.stream().map(u -> new String[]{
                    esc(u.name()), String.valueOf(u.created()), String.valueOf(u.submitted()), String.valueOf(u.won())}).toList());
        }
        close(b);
        return new Report("[입찰공고] " + title + " 월간 영업 보고 · 제출 " + submitted + " · 수주 " + won, b.toString());
    }

    private long moved(String status, Timestamp from, Timestamp to) {
        return count("select count(distinct deal_id) from deal_status_history where to_status = ? and changed_at >= ? and changed_at < ?",
                status, from, to);
    }

    private long count(String sql, Object... args) {
        Long v = jdbc.queryForObject(sql, Long.class, args);
        return v == null ? 0 : v;
    }

    // ---------- HTML 조각 ----------

    private void open(StringBuilder b, String kind, String when) {
        b.append("<!DOCTYPE html><html lang=\"ko\"><head><meta charset=\"utf-8\"><title>").append(esc(kind)).append("</title></head>")
                .append("<body style=\"margin:0;background:#f2f4f6;font-family:'Malgun Gothic','Apple SD Gothic Neo',sans-serif;color:#191f28;word-break:keep-all\">")
                .append("<div style=\"max-width:680px;margin:0 auto;padding:24px 16px\">")
                .append("<div style=\"background:#1b64da;color:#fff;border-radius:16px 16px 0 0;padding:20px 24px\">")
                .append("<div style=\"font-size:13px;opacity:.85\">아코스쿨 영업관리 · 입찰공고</div>")
                .append("<div style=\"font-size:22px;font-weight:700;margin-top:4px\">").append(esc(kind)).append("</div>")
                .append("<div style=\"font-size:14px;opacity:.9;margin-top:2px\">").append(esc(when)).append("</div></div>")
                .append("<div style=\"background:#fff;border-radius:0 0 16px 16px;padding:8px 24px 24px\">");
    }

    private void close(StringBuilder b) {
        b.append("<div style=\"margin-top:28px;text-align:center\"><a href=\"").append(esc(publicUrl))
                .append("\" style=\"display:inline-block;background:#1b64da;color:#fff;text-decoration:none;padding:10px 20px;border-radius:10px;font-size:14px\">영업관리 열기</a></div>")
                .append("</div><div style=\"color:#8b95a1;font-size:12px;text-align:center;margin-top:12px\">")
                .append("받는 사람·보내기 설정은 영업관리 → 회사 정보에서 바꿀 수 있어요.</div></div></body></html>");
    }

    private static void tiles(StringBuilder b, String[][] tiles) {
        b.append("<table role=\"presentation\" style=\"width:100%;border-collapse:separate;border-spacing:8px;margin:12px -8px 0\"><tr>");
        for (String[] t : tiles) {
            b.append("<td style=\"background:#f2f4f6;border-radius:12px;padding:12px;text-align:center;width:25%\">")
                    .append("<div style=\"font-size:12px;color:#6b7684\">").append(esc(t[0])).append("</div>")
                    .append("<div style=\"font-size:20px;font-weight:700;margin-top:4px\">").append(esc(t[1])).append("</div></td>");
        }
        b.append("</tr></table>");
    }

    private static void section(StringBuilder b, String title) {
        b.append("<h2 style=\"font-size:16px;margin:28px 0 4px;padding-bottom:8px;border-bottom:2px solid #191f28\">").append(esc(title)).append("</h2>");
    }

    private static void empty(StringBuilder b, String text) {
        b.append("<div style=\"color:#8b95a1;font-size:14px;padding:12px 0\">").append(esc(text)).append("</div>");
    }

    private static void chip(StringBuilder b, String text, String bg, String fg) {
        b.append("<span style=\"display:inline-block;background:").append(bg).append(";color:").append(fg)
                .append(";font-size:12px;border-radius:6px;padding:2px 8px;margin:0 4px 4px 0\">").append(esc(text)).append("</span>");
    }

    /** cells 는 이미 이스케이프한 HTML. */
    private static void table(StringBuilder b, String[] head, List<String[]> rows) {
        b.append("<table style=\"width:100%;border-collapse:collapse;font-size:14px;margin-top:8px\"><tr>");
        for (String h : head) {
            b.append("<th style=\"text-align:left;color:#6b7684;font-weight:500;font-size:12px;padding:8px 6px;border-bottom:1px solid #e5e8eb\">").append(esc(h)).append("</th>");
        }
        b.append("</tr>");
        for (String[] r : rows) {
            b.append("<tr>");
            for (String c : r) {
                b.append("<td style=\"padding:10px 6px;border-bottom:1px solid #f2f4f6;vertical-align:top\">").append(c).append("</td>");
            }
            b.append("</tr>");
        }
        b.append("</table>");
    }

    private static String link(String href, String text) {
        return "<a href=\"" + esc(href) + "\" style=\"color:#1b64da;text-decoration:none\">" + esc(text) + "</a>";
    }

    private String when(Instant t) {
        if (t == null) {
            return "미정";
        }
        LocalDateTime l = LocalDateTime.ofInstant(t, zone);
        return l.format(DateTimeFormatter.ofPattern("M/d")) + "(" + l.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.KOREAN) + ") "
                + l.format(DateTimeFormatter.ofPattern("HH:mm"));
    }

    private static String date(LocalDate d) {
        return d.format(DateTimeFormatter.ofPattern("yyyy-MM-dd")) + "(" + d.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.KOREAN) + ")";
    }

    static String won(long amount) {
        if (amount >= 100_000_000) {
            return String.format("%.1f억 원", amount / 100_000_000.0);
        }
        if (amount >= 10_000) {
            return NumberFormat.getIntegerInstance(Locale.KOREA).format(Math.round(amount / 10_000.0)) + "만 원";
        }
        return NumberFormat.getIntegerInstance(Locale.KOREA).format(amount) + "원";
    }

    static String esc(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
    }

    private static List<String> strings(Array a) throws SQLException {
        return a == null ? List.of() : Arrays.stream((Object[]) a.getArray()).map(String::valueOf).toList();
    }

    private static Instant ts(Timestamp t) {
        return t == null ? null : t.toInstant();
    }
}
