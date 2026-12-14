package kr.aicoschool.bid.web;

import kr.aicoschool.bid.config.BidProperties;
import kr.aicoschool.bid.deal.DealStatus;
import kr.aicoschool.bid.notice.Relevance;
import kr.aicoschool.bid.notice.Tags;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.*;

@RestController
public class StatsController {

    public record Stage(DealStatus status, String label, long count, Double avgDays) {
    }

    public record CategoryRow(String category, long notices, long deals, long won, long lost, Double winRate) {
    }

    public record MonthRow(String month, long notices, long deals, long submitted, long won, long lost) {
    }

    public record Stats(Double winRate, long won, long lost, long activeDeals, long openNotices,
                        List<Stage> stages, List<CategoryRow> categories, List<MonthRow> months) {
    }

    /** 공고 목록 머리 요약: 우리 분야 오늘·내일 마감, 어제부터 새로 들어온 우리 분야 공고, 진행 중 영업, 수주율 */
    public record Today(long dueSoon, long newSince, long activeDeals, Double winRate) {
    }

    /** "우리 분야": 우리 회사 관련 공고(notice.Relevance) 중 취소가 아닌 것. */
    static final String RELEVANT = Relevance.SQL + " and not ('" + Tags.CANCELED + "' = any(n.tags))";

    private final NamedParameterJdbcTemplate jdbc;
    private final Clock clock;
    private final ZoneId zone;

    public StatsController(NamedParameterJdbcTemplate jdbc, Clock clock, BidProperties props) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.zone = props.zone();
    }

    @GetMapping("/api/stats")
    public Stats stats() {
        Instant now = clock.instant();
        var none = new MapSqlParameterSource("now", Timestamp.from(now));

        Map<DealStatus, Long> byStatus = new EnumMap<>(DealStatus.class);
        jdbc.query("select status, count(*) c from deal group by status", none,
                rs -> { byStatus.put(DealStatus.valueOf(rs.getString("status")), rs.getLong("c")); });

        List<StatsMath.Change> changes = jdbc.query(
                "select deal_id, to_status, changed_at from deal_status_history order by deal_id, changed_at, id", none,
                (rs, i) -> new StatsMath.Change(rs.getLong(1), DealStatus.valueOf(rs.getString(2)), rs.getTimestamp(3).toInstant()));
        Map<DealStatus, Double> avg = StatsMath.avgDaysInStage(changes);

        List<Stage> stages = Arrays.stream(DealStatus.values())
                .map(s -> new Stage(s, s.label(), byStatus.getOrDefault(s, 0L), avg.get(s))).toList();
        long won = byStatus.getOrDefault(DealStatus.WON, 0L);
        long lost = byStatus.getOrDefault(DealStatus.LOST, 0L);
        long active = Arrays.stream(DealStatus.values()).filter(s -> !s.isClosed()).mapToLong(s -> byStatus.getOrDefault(s, 0L)).sum();
        long open = Objects.requireNonNull(jdbc.queryForObject(
                "select count(*) from notice where excluded = false and not ('취소' = any(tags)) and (deadline_at is null or deadline_at >= :now)", none, Long.class));

        List<CategoryRow> cats = jdbc.query("""
                select c.category, count(*) notices, count(d.id) deals,
                       count(*) filter (where d.status = 'WON') won, count(*) filter (where d.status = 'LOST') lost
                from notice n cross join lateral unnest(n.categories) as c(category)
                left join deal d on d.notice_id = n.id
                where n.excluded = false
                group by c.category order by notices desc, c.category
                """, none, (rs, i) -> new CategoryRow(rs.getString(1), rs.getLong(2), rs.getLong(3), rs.getLong(4), rs.getLong(5),
                StatsMath.winRate(rs.getLong(4), rs.getLong(5))));

        return new Stats(StatsMath.winRate(won, lost), won, lost, active, open, stages, cats, months(now));
    }

    @GetMapping("/api/stats/today")
    public Today today() {
        Instant now = clock.instant();
        java.time.LocalDate day = now.atZone(zone).toLocalDate();
        var p = new MapSqlParameterSource("now", Timestamp.from(now))
                .addValue("end", Timestamp.from(day.plusDays(2).atStartOfDay(zone).toInstant()))       // 내일 끝(모레 0시)
                .addValue("since", Timestamp.from(day.minusDays(1).atStartOfDay(zone).toInstant()));   // 어제 0시
        long due = Objects.requireNonNull(jdbc.queryForObject(
                "select count(*) from notice n where " + RELEVANT + " and n.deadline_at >= :now and n.deadline_at < :end", p, Long.class));
        long fresh = Objects.requireNonNull(jdbc.queryForObject(
                "select count(*) from notice n where " + RELEVANT + " and n.first_seen_at >= :since", p, Long.class));
        Map<DealStatus, Long> byStatus = new EnumMap<>(DealStatus.class);
        jdbc.query("select status, count(*) c from deal group by status", p,
                rs -> { byStatus.put(DealStatus.valueOf(rs.getString("status")), rs.getLong("c")); });
        long active = Arrays.stream(DealStatus.values()).filter(s -> !s.isClosed()).mapToLong(s -> byStatus.getOrDefault(s, 0L)).sum();
        return new Today(due, fresh, active,
                StatsMath.winRate(byStatus.getOrDefault(DealStatus.WON, 0L), byStatus.getOrDefault(DealStatus.LOST, 0L)));
    }

    /** 최근 12달(이번 달 포함). 공고는 처음 모은 달, 딜은 만든 달, 제출·수주·탈락은 그 단계로 옮긴 달. */
    private List<MonthRow> months(Instant now) {
        YearMonth last = YearMonth.from(now.atZone(zone));
        YearMonth first = last.minusMonths(11);
        var p = new MapSqlParameterSource("from", Timestamp.from(first.atDay(1).atStartOfDay(zone).toInstant()))
                .addValue("zone", zone.getId());
        Map<String, long[]> m = new LinkedHashMap<>();
        for (YearMonth ym = first; !ym.isAfter(last); ym = ym.plusMonths(1)) {
            m.put(ym.toString(), new long[5]);
        }
        fill(m, 0, "select to_char(first_seen_at at time zone :zone, 'YYYY-MM') ym, count(*) from notice where first_seen_at >= :from and excluded = false group by 1", p);
        fill(m, 1, "select to_char(created_at at time zone :zone, 'YYYY-MM') ym, count(*) from deal where created_at >= :from group by 1", p);
        String hist = "select to_char(changed_at at time zone :zone, 'YYYY-MM') ym, count(distinct deal_id) from deal_status_history where changed_at >= :from and to_status = '%s' group by 1";
        fill(m, 2, hist.formatted("SUBMITTED"), p);
        fill(m, 3, hist.formatted("WON"), p);
        fill(m, 4, hist.formatted("LOST"), p);
        return m.entrySet().stream().map(e -> new MonthRow(e.getKey(), e.getValue()[0], e.getValue()[1], e.getValue()[2], e.getValue()[3], e.getValue()[4])).toList();
    }

    private void fill(Map<String, long[]> m, int col, String sql, MapSqlParameterSource p) {
        jdbc.query(sql, p, rs -> {
            long[] row = m.get(rs.getString(1));
            if (row != null) {
                row[col] = rs.getLong(2);
            }
        });
    }
}
