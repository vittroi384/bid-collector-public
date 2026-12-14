package kr.aicoschool.bid.ops;

import kr.aicoschool.bid.notice.Source;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 출처별 수집 상태를 collection_run 표에서 읽는다. 지표(CollectMetrics)와 관리자 경고 띠(OpsController)가 같이 쓴다.
 * 수집 코드(CollectionService)는 건드리지 않고 이미 남는 기록만 본다 → 앱을 다시 켜도 누적 수가 이어진다.
 */
@Service
public class CollectHealth {

    /** 이만큼 성공한 수집이 없으면 경고 */
    public static final Duration STALE = Duration.ofHours(24);

    public record SourceState(Source source, String lastStatus, Instant lastStartedAt, Instant lastFinishedAt,
                              int lastFetched, int lastInserted, String lastMessage, Instant lastSuccessAt) {
    }

    public record Totals(Map<String, Long> runsByStatus, long finishedRuns, double durationSeconds, long fetched, long inserted) {
    }

    public record Alert(Source source, String label, String reason, String message) {
    }

    private static final Pattern CODE = Pattern.compile("(?:오류|HTTP)\\s+(-?[A-Za-z0-9_]*)\\s*:");

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public CollectHealth(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** 출처마다 마지막 수집 한 번과 마지막 성공 시각. 한 번도 안 돈 출처는 빠진다. */
    public Map<Source, SourceState> latest() {
        Map<String, Instant> ok = new HashMap<>();
        jdbc.query("select source, max(finished_at) from collection_run where status = 'SUCCESS' group by source",
                rs -> { ok.put(rs.getString(1), ts(rs.getTimestamp(2))); });
        Map<Source, SourceState> out = new EnumMap<>(Source.class);
        jdbc.query("""
                select distinct on (source) source, status, started_at, finished_at, fetched, inserted, message
                from collection_run order by source, started_at desc, id desc
                """, rs -> {
            Source s = source(rs.getString("source"));
            if (s != null) {
                out.put(s, new SourceState(s, rs.getString("status"), ts(rs.getTimestamp("started_at")), ts(rs.getTimestamp("finished_at")),
                        rs.getInt("fetched"), rs.getInt("inserted"), rs.getString("message"), ok.get(s.name())));
            }
        });
        return out;
    }

    /** 출처별 누적: 상태별 횟수, 끝난 수집의 걸린 시간 합, 받은·새로 넣은 건수 합. */
    public Map<Source, Totals> totals() {
        Map<Source, Map<String, Long>> byStatus = new EnumMap<>(Source.class);
        jdbc.query("select source, status, count(*) from collection_run group by source, status", rs -> {
            Source s = source(rs.getString(1));
            if (s != null) {
                byStatus.computeIfAbsent(s, k -> new HashMap<>()).put(rs.getString(2), rs.getLong(3));
            }
        });
        Map<Source, Totals> out = new EnumMap<>(Source.class);
        jdbc.query("""
                select source, count(*) filter (where status in ('SUCCESS', 'FAILED')),
                       coalesce(sum(extract(epoch from finished_at - started_at)) filter (where status in ('SUCCESS', 'FAILED')), 0),
                       coalesce(sum(fetched), 0), coalesce(sum(inserted), 0)
                from collection_run where finished_at is not null group by source
                """, rs -> {
            Source s = source(rs.getString(1));
            if (s != null) {
                out.put(s, new Totals(byStatus.getOrDefault(s, Map.of()), rs.getLong(2), rs.getDouble(3), rs.getLong(4), rs.getLong(5)));
            }
        });
        byStatus.forEach((s, m) -> out.putIfAbsent(s, new Totals(m, 0, 0, 0, 0)));
        return out;
    }

    /** 실패한 수집의 공공 API 오류 코드별 횟수. 메시지 모양("… 오류 07: …", "… HTTP 500: …")에서 코드를 읽는다. */
    public Map<Source, Map<String, Long>> errorCodes() {
        Map<Source, Map<String, Long>> out = new EnumMap<>(Source.class);
        jdbc.query("select source, message from collection_run where status = 'FAILED'", rs -> {
            Source s = source(rs.getString(1));
            if (s != null) {
                out.computeIfAbsent(s, k -> new TreeMap<>()).merge(code(rs.getString(2)), 1L, Long::sum);
            }
        });
        return out;
    }

    static String code(String message) {
        if (message == null) {
            return "기타";
        }
        Matcher m = CODE.matcher(message);
        if (!m.find()) {
            return "기타";
        }
        return m.group(1).isEmpty() ? "없음" : m.group(1);
    }

    /** 관리자 경고: 마지막 수집이 실패했거나, 꺼져 있지 않은데(건너뜀이 아닌데) 24시간 넘게 성공이 없는 출처. */
    public List<Alert> alerts() {
        Instant now = clock.instant();
        List<Alert> out = new ArrayList<>();
        for (SourceState s : latest().values()) {
            if ("SKIPPED".equals(s.lastStatus())) {
                continue;   // 키가 없어 꺼 둔 출처
            }
            if ("FAILED".equals(s.lastStatus())) {
                out.add(new Alert(s.source(), s.source().label(), "마지막 수집 실패", s.lastMessage()));
            } else if (s.lastSuccessAt() == null || s.lastSuccessAt().isBefore(now.minus(STALE))) {
                String since = s.lastSuccessAt() == null ? "성공한 수집이 아직 없어요"
                        : Duration.between(s.lastSuccessAt(), now).toHours() + "시간째 성공한 수집이 없어요";
                out.add(new Alert(s.source(), s.source().label(), since, null));
            }
        }
        return out;
    }

    private static Source source(String name) {
        try {
            return Source.valueOf(name);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static Instant ts(Timestamp t) {
        return t == null ? null : t.toInstant();
    }
}
