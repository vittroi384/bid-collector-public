package kr.aicoschool.bid.web;

import kr.aicoschool.bid.deal.DealStatus;
import kr.aicoschool.bid.notice.Relevance;
import kr.aicoschool.bid.notice.Source;
import kr.aicoschool.bid.notice.Tags;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

/**
 * 공고 목록 검색. 거르기는 모두 SQL 에서 한다.
 * 정렬 "추천"만 점수(RecommendationScore)를 자바에서 매기므로, 걸러진 공고의 가벼운 열만 다 읽어 순서를 정한 뒤 한 쪽만 자세히 읽는다.
 */
@Service
public class NoticeQuery {

    public enum Sort { DEADLINE, NEWEST, RECOMMEND }

    public record Filter(String q, List<String> categories, List<String> tags, List<Source> sources,
                         boolean includeExcluded, boolean includeCanceled, boolean openOnly, LocalDate deadlineFrom, LocalDate deadlineTo,
                         boolean mine, boolean hasDeal, Sort sort, int page, int size,
                         boolean hideLinkedPrespec, boolean collapseDuplicates, boolean relevantOnly, boolean aiPick) {

        /** aiPick(AI 판정 추천·검토만, V37 notice_ai) 을 더하기 전 모양. aiPick = false. */
        public Filter(String q, List<String> categories, List<String> tags, List<Source> sources,
                      boolean includeExcluded, boolean includeCanceled, boolean openOnly, LocalDate deadlineFrom, LocalDate deadlineTo,
                      boolean mine, boolean hasDeal, Sort sort, int page, int size,
                      boolean hideLinkedPrespec, boolean collapseDuplicates, boolean relevantOnly) {
            this(q, categories, tags, sources, includeExcluded, includeCanceled, openOnly, deadlineFrom, deadlineTo,
                    mine, hasDeal, sort, page, size, hideLinkedPrespec, collapseDuplicates, relevantOnly, false);
        }

        /** relevantOnly(우리 회사 관련 공고만, notice.Relevance) 를 더하기 전 모양. 예전처럼 전체 공고. */
        public Filter(String q, List<String> categories, List<String> tags, List<Source> sources,
                      boolean includeExcluded, boolean includeCanceled, boolean openOnly, LocalDate deadlineFrom, LocalDate deadlineTo,
                      boolean mine, boolean hasDeal, Sort sort, int page, int size,
                      boolean hideLinkedPrespec, boolean collapseDuplicates) {
            this(q, categories, tags, sources, includeExcluded, includeCanceled, openOnly, deadlineFrom, deadlineTo,
                    mine, hasDeal, sort, page, size, hideLinkedPrespec, collapseDuplicates, false);
        }

        /**
         * hideLinkedPrespec·collapseDuplicates 를 더하기 전 모양. 새 두 값은 false.
         * hideLinkedPrespec: 본공고가 이미 올라온 사전규격 줄을 숨김. collapseDuplicates: 여러 출처 같은 공고는 대표 한 줄만.
         */
        public Filter(String q, List<String> categories, List<String> tags, List<Source> sources,
                      boolean includeExcluded, boolean includeCanceled, boolean openOnly, LocalDate deadlineFrom, LocalDate deadlineTo,
                      boolean mine, boolean hasDeal, Sort sort, int page, int size) {
            this(q, categories, tags, sources, includeExcluded, includeCanceled, openOnly, deadlineFrom, deadlineTo,
                    mine, hasDeal, sort, page, size, false, false, false);
        }

        Filter withRelevantOnly(boolean on) {
            return new Filter(q, categories, tags, sources, includeExcluded, includeCanceled, openOnly, deadlineFrom, deadlineTo,
                    mine, hasDeal, sort, page, size, hideLinkedPrespec, collapseDuplicates, on, aiPick);
        }
    }

    public record DealBrief(long id, DealStatus status, String statusLabel, Long assigneeId, String assigneeName) {
    }

    public record Item(long id, Source source, String sourceLabel, String title, String organization, String kind,
                       String region, Instant postedAt, Instant deadlineAt, String detailUrl, Long amount,
                       List<String> categories, List<String> tags, boolean excluded, String excludedBy,
                       DealBrief deal, int score, List<String> scoreReasons, Integer aiScore, String aiVerdict) {
    }

    /** relevantTotal·allTotal: 같은 조건에서 관련 공고만 셌을 때와 전체를 셌을 때(화면의 "관련 N건 · 전체 M건 보기"). */
    public record Page(List<Item> items, long total, int page, int size, long relevantTotal, long allTotal) {
    }

    private static final String SELECT = """
            select n.id, n.source, n.title, n.organization, n.kind, n.region, n.posted_at, n.deadline_at, n.detail_url,
                   n.amount, n.categories, n.tags, n.excluded, n.excluded_by,
                   d.id as deal_id, d.status as deal_status, d.assignee_id, u.display_name as assignee_name,
                   ai.score as ai_score, ai.verdict as ai_verdict
            from notice n
            left join deal d on d.notice_id = n.id
            left join app_user u on u.id = d.assignee_id
            left join notice_ai ai on ai.notice_id = n.id
            """;

    private final NamedParameterJdbcTemplate jdbc;
    private final Clock clock;
    private final ZoneId zone;

    public NoticeQuery(NamedParameterJdbcTemplate jdbc, Clock clock, kr.aicoschool.bid.config.BidProperties props) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.zone = props.zone();
    }

    public Page search(Filter f, Long me) {
        Instant now = clock.instant();
        MapSqlParameterSource p = new MapSqlParameterSource("now", Timestamp.from(now));
        String where = where(f, me, p);
        long total = count(where, p);
        long other = count(where(f.withRelevantOnly(!f.relevantOnly()), me, p), p);
        long relevantTotal = f.relevantOnly() ? total : other;
        long allTotal = f.relevantOnly() ? other : total;
        int offset = f.page() * f.size();
        if (offset >= total) {
            return new Page(List.of(), total, f.page(), f.size(), relevantTotal, allTotal);
        }

        List<Item> items;
        if (f.sort() == Sort.RECOMMEND) {
            record Light(long id, int score, Instant deadline, Instant posted, boolean closed) {
            }
            List<Light> all = jdbc.query("select n.id, n.tags, n.categories, n.deadline_at, n.posted_at "
                    + "from notice n left join deal d on d.notice_id = n.id" + where, p, (rs, i) -> {
                Instant deadline = instant(rs.getTimestamp("deadline_at"));
                int score = RecommendationScore.of(strings(rs.getArray("tags")), strings(rs.getArray("categories")), deadline, now).points();
                return new Light(rs.getLong("id"), score, deadline, instant(rs.getTimestamp("posted_at")), deadline != null && deadline.isBefore(now));
            });
            all.sort(Comparator.comparingInt(Light::score).reversed()
                    .thenComparing(Light::deadline, Comparator.nullsLast(Comparator.naturalOrder()))
                    .thenComparing(Light::posted, Comparator.nullsLast(Comparator.reverseOrder()))
                    .thenComparing(Comparator.comparingLong(Light::id).reversed()));
            List<Long> ids = all.subList(offset, Math.min(offset + f.size(), all.size())).stream().map(Light::id).toList();
            Map<Long, Item> byId = new HashMap<>();
            for (Item it : jdbc.query(SELECT + " where n.id in (:ids)", new MapSqlParameterSource("ids", ids), (rs, i) -> item(rs, now))) {
                byId.put(it.id(), it);
            }
            items = ids.stream().map(byId::get).filter(Objects::nonNull).toList();
        } else {
            String order = switch (f.sort()) {
                // 마감 안 지난 것 먼저, 그 안에서 마감 가까운 순. 마감 없는 것은 뒤로
                case DEADLINE -> " order by (n.deadline_at is not null and n.deadline_at < :now), n.deadline_at asc nulls last, n.id desc";
                default -> " order by n.posted_at desc nulls last, n.id desc";
            };
            p.addValue("limit", f.size()).addValue("offset", offset);
            items = jdbc.query(SELECT + where + order + " limit :limit offset :offset", p, (rs, i) -> item(rs, now));
        }
        return new Page(items, total, f.page(), f.size(), relevantTotal, allTotal);
    }

    private long count(String where, MapSqlParameterSource p) {
        return Objects.requireNonNull(jdbc.queryForObject(
                "select count(*) from notice n left join deal d on d.notice_id = n.id" + where, p, Long.class));
    }

    /** 저장 검색의 "새 공고 N": 같은 조건에서 since 뒤에 처음 모은 공고 수. */
    public long countSeenAfter(Filter f, Long me, Instant since) {
        MapSqlParameterSource p = new MapSqlParameterSource("now", Timestamp.from(clock.instant()));
        String where = where(f, me, p);
        p.addValue("since", Timestamp.from(since));
        String sql = "select count(*) from notice n left join deal d on d.notice_id = n.id" + where
                + (where.isEmpty() ? " where " : " and ") + "n.first_seen_at > :since";
        return Objects.requireNonNull(jdbc.queryForObject(sql, p, Long.class));
    }

    private String where(Filter f, Long me, MapSqlParameterSource p) {
        List<String> w = new ArrayList<>();
        if (!f.includeExcluded()) {
            w.add("n.excluded = false");
        }
        if (f.aiPick()) {   // AI 가 추천·검토로 본 것만. 키워드에 안 걸린 공고도 보이게 relevantOnly 는 안 건다
            w.add("exists (select 1 from notice_ai a where a.notice_id = n.id and a.verdict in ('추천', '검토'))");
        } else if (f.relevantOnly()) {
            w.add(Relevance.SQL);   // 우리 회사 관련 공고만(제외된 공고는 늘 빠진다)
        }
        if (!f.includeCanceled()) {
            p.addValue("canceled", Tags.CANCELED);
            w.add("not (:canceled = any(n.tags))");   // 취소 공고는 "취소된 공고 보기" 때만
        }
        if (f.q() != null && !f.q().isBlank()) {
            p.addValue("q", "%" + escapeLike(f.q().strip()) + "%");
            w.add("(n.title ilike :q or n.organization ilike :q or n.demand_org ilike :q)");
        }
        if (!f.categories().isEmpty()) {
            p.addValue("cats", f.categories());
            w.add("n.categories && array[:cats]::text[]");   // 고른 분야 중 하나라도
        }
        if (!f.tags().isEmpty()) {
            p.addValue("tags", f.tags());
            w.add("n.tags @> array[:tags]::text[]");          // 고른 표시를 모두 가진 것
        }
        if (!f.sources().isEmpty()) {
            p.addValue("sources", f.sources().stream().map(Enum::name).toList());
            w.add("n.source in (:sources)");
        }
        if (f.openOnly()) {
            w.add("(n.deadline_at is null or n.deadline_at >= :now)");
        }
        if (f.deadlineFrom() != null) {
            p.addValue("dFrom", Timestamp.from(f.deadlineFrom().atStartOfDay(zone).toInstant()));
            w.add("n.deadline_at >= :dFrom");
        }
        if (f.deadlineTo() != null) {
            p.addValue("dTo", Timestamp.from(f.deadlineTo().plusDays(1).atStartOfDay(zone).toInstant()));
            w.add("n.deadline_at < :dTo");
        }
        if (f.mine()) {
            p.addValue("me", me);
            w.add("d.assignee_id = :me");
        }
        if (f.hasDeal()) {
            w.add("d.id is not null");
        }
        if (f.hideLinkedPrespec()) {   // 사전규격 → 본공고 연결: V10 prespec_link
            w.add("not exists (select 1 from prespec_link pl where pl.prespec_id = n.id)");
        }
        if (f.collapseDuplicates()) {  // 같은 공고 묶음(V12 notice_dup)에서 대표가 아닌 줄은 숨김
            w.add("not exists (select 1 from notice_dup nd where nd.notice_id = n.id and not nd.is_primary)");
        }
        return w.isEmpty() ? "" : " where " + String.join(" and ", w);
    }

    static String escapeLike(String s) {
        return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static Item item(ResultSet rs, Instant now) throws SQLException {
        Source source = Source.valueOf(rs.getString("source"));
        List<String> tags = strings(rs.getArray("tags"));
        List<String> cats = strings(rs.getArray("categories"));
        Instant deadline = instant(rs.getTimestamp("deadline_at"));
        DealBrief deal = null;
        if (rs.getObject("deal_id") != null) {
            DealStatus s = DealStatus.valueOf(rs.getString("deal_status"));
            deal = new DealBrief(rs.getLong("deal_id"), s, s.label(), (Long) rs.getObject("assignee_id"), rs.getString("assignee_name"));
        }
        var score = RecommendationScore.of(tags, cats, deadline, now);
        return new Item(rs.getLong("id"), source, source.label(), rs.getString("title"), rs.getString("organization"),
                rs.getString("kind"), rs.getString("region"), instant(rs.getTimestamp("posted_at")), deadline,
                rs.getString("detail_url"), (Long) rs.getObject("amount"), cats, tags, rs.getBoolean("excluded"),
                rs.getString("excluded_by"), deal, score.points(), score.reasons(),
                rs.getObject("ai_score") == null ? null : rs.getInt("ai_score"), rs.getString("ai_verdict"));
    }

    static Instant instant(Timestamp t) {
        return t == null ? null : t.toInstant();
    }

    static List<String> strings(Array a) throws SQLException {
        return a == null ? List.of() : List.of((String[]) a.getArray());
    }
}
