package kr.aicoschool.bid.org;

import kr.aicoschool.bid.config.BidProperties;
import kr.aicoschool.bid.deal.DealStatus;
import kr.aicoschool.bid.notice.Source;
import kr.aicoschool.bid.notice.Tags;
import kr.aicoschool.bid.web.ApiError;
import kr.aicoschool.bid.web.StatsMath;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.sql.Array;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * 기관 페이지: 이 기관(공고기관 또는 수요기관 이름이 같은 것)이 낸 공고와 우리 영업 이력.
 * 이름이 조금만 달라도(띄어쓰기·괄호) 다른 기관으로 본다 [미확인: 기관 코드로 묶기는 출처마다 코드가 달라 보류].
 * 낙찰 이력은 /api/awards(AwardController) 를 화면이 따로 부른다.
 */
@RestController
@RequestMapping("/api/orgs")
public class OrgController {

    public record Count(String key, long count) {
    }

    public record NoticeRow(long id, String title, Source source, String sourceLabel, Instant postedAt, Instant deadlineAt,
                            Long amount, List<String> categories, DealStatus dealStatus, String dealStatusLabel) {
    }

    public record DealRow(long dealId, long noticeId, String title, DealStatus status, String statusLabel, String assigneeName,
                          Long bidAmount, Long amount, Instant updatedAt) {
    }

    public record Summary(String name, long notices, long openNotices, List<Count> byYear, List<Count> byCategory,
                          List<NoticeRow> recent, List<DealRow> deals, long won, long lost, long activeDeals, Double winRate) {
    }

    static final int RECENT = 30;
    private static final String MATCH = "(n.organization = :name or n.demand_org = :name)";

    private final NamedParameterJdbcTemplate jdbc;
    private final Clock clock;
    private final String zone;

    public OrgController(NamedParameterJdbcTemplate jdbc, Clock clock, BidProperties props) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.zone = props.zone().getId();
    }

    @GetMapping
    public Summary summary(@RequestParam String name) {
        String org = name == null ? "" : name.strip();
        if (org.isEmpty() || org.length() > 200) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "기관 이름을 다시 확인해 주세요");
        }
        var p = new MapSqlParameterSource("name", org).addValue("zone", zone).addValue("canceled", Tags.CANCELED)
                .addValue("now", Timestamp.from(clock.instant()));
        // 취소 공고는 세지 않는다(같은 사업이 두 번 세어지지 않게). 제외된 공고는 이 기관이 낸 것이니 센다
        String base = " from notice n where " + MATCH + " and not (:canceled = any(n.tags))";
        long total = Objects.requireNonNull(jdbc.queryForObject("select count(*)" + base, p, Long.class));
        long open = Objects.requireNonNull(jdbc.queryForObject("select count(*)" + base + " and n.excluded = false and n.deadline_at >= :now", p, Long.class));
        List<Count> byYear = jdbc.query("select extract(year from coalesce(n.posted_at, n.first_seen_at) at time zone :zone)::int y, count(*)"
                + base + " group by 1 order by 1 desc", p, (rs, i) -> new Count(String.valueOf(rs.getInt(1)), rs.getLong(2)));
        List<Count> byCategory = jdbc.query("select coalesce(c.category, '분야 없음'), count(*) from notice n"
                + " left join lateral unnest(n.categories) as c(category) on true where " + MATCH + " and not (:canceled = any(n.tags))"
                + " group by 1 order by 2 desc, 1 limit 12", p, (rs, i) -> new Count(rs.getString(1), rs.getLong(2)));
        p.addValue("limit", RECENT);
        List<NoticeRow> recent = jdbc.query("""
                select n.id, n.title, n.source, n.posted_at, n.deadline_at, n.amount, n.categories, d.status
                from notice n left join deal d on d.notice_id = n.id
                where """ + MATCH + """
                 and not (:canceled = any(n.tags))
                order by coalesce(n.posted_at, n.first_seen_at) desc, n.id desc limit :limit""", p, (rs, i) -> {
            Source s = Source.valueOf(rs.getString("source"));
            DealStatus st = rs.getString("status") == null ? null : DealStatus.valueOf(rs.getString("status"));
            return new NoticeRow(rs.getLong("id"), rs.getString("title"), s, s.label(), ts(rs.getTimestamp("posted_at")),
                    ts(rs.getTimestamp("deadline_at")), (Long) rs.getObject("amount"), strings(rs.getArray("categories")),
                    st, st == null ? null : st.label());
        });
        List<DealRow> deals = jdbc.query("""
                select d.id, n.id as notice_id, n.title, d.status, u.display_name, d.bid_amount, n.amount, d.updated_at
                from deal d join notice n on n.id = d.notice_id left join app_user u on u.id = d.assignee_id
                where """ + MATCH + " order by d.updated_at desc, d.id desc", p, (rs, i) -> {
            DealStatus st = DealStatus.valueOf(rs.getString("status"));
            return new DealRow(rs.getLong("id"), rs.getLong("notice_id"), rs.getString("title"), st, st.label(),
                    rs.getString("display_name"), (Long) rs.getObject("bid_amount"), (Long) rs.getObject("amount"),
                    ts(rs.getTimestamp("updated_at")));
        });
        long won = deals.stream().filter(d -> d.status() == DealStatus.WON).count();
        long lost = deals.stream().filter(d -> d.status() == DealStatus.LOST).count();
        long active = deals.stream().filter(d -> !d.status().isClosed()).count();
        return new Summary(org, total, open, byYear, byCategory, recent, deals, won, lost, active, StatsMath.winRate(won, lost));
    }

    private static Instant ts(Timestamp t) {
        return t == null ? null : t.toInstant();
    }

    private static List<String> strings(Array a) throws SQLException {
        return a == null ? List.of() : List.of((String[]) a.getArray());
    }
}
