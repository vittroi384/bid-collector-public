package kr.aicoschool.bid.web;

import kr.aicoschool.bid.collect.CollectionService;
import kr.aicoschool.bid.notice.Source;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 출처별 수집 현황과 관리자의 "지금 수집".
 * 이미 돌고 있으면 409: 이 버튼으로 시작한 것(running) 또는 정기 수집이 남긴 RUNNING 기록(2시간 안)으로 본다.
 */
@RestController
@RequestMapping("/api/collect")
public class CollectController {

    private static final Logger log = LoggerFactory.getLogger(CollectController.class);
    /** 서버가 죽어 RUNNING 으로 남은 기록이 버튼을 영원히 막지 않게 */
    static final Duration STALE = Duration.ofHours(2);

    public record LastRun(String status, Instant startedAt, Instant finishedAt, int fetched, int inserted, int updated,
                          String message, Instant windowFrom, Instant windowTo) {
    }

    public record SourceStatus(Source source, String label, LastRun last, Instant lastSuccessAt, long notices) {
    }

    public record Status(boolean running, List<SourceStatus> sources) {
    }

    private final CollectionService collection;
    private final TaskExecutor executor;
    private final NamedParameterJdbcTemplate jdbc;
    private final Clock clock;
    private final AtomicBoolean running = new AtomicBoolean(false);

    public CollectController(CollectionService collection, @Qualifier("applicationTaskExecutor") TaskExecutor executor,
                             NamedParameterJdbcTemplate jdbc, Clock clock) {
        this.collection = collection;
        this.executor = executor;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @GetMapping("/status")
    public Status status() {
        var p = new MapSqlParameterSource();
        Map<String, LastRun> last = new HashMap<>();
        jdbc.query("""
                select distinct on (source) source, status, started_at, finished_at, fetched, inserted, updated, message, window_from, window_to
                from collection_run order by source, started_at desc, id desc
                """, p, rs -> {
            last.put(rs.getString("source"), new LastRun(rs.getString("status"), ts(rs.getTimestamp("started_at")),
                    ts(rs.getTimestamp("finished_at")), rs.getInt("fetched"), rs.getInt("inserted"), rs.getInt("updated"),
                    rs.getString("message"), ts(rs.getTimestamp("window_from")), ts(rs.getTimestamp("window_to"))));
        });
        Map<String, Instant> ok = new HashMap<>();
        jdbc.query("select source, max(finished_at) from collection_run where status = 'SUCCESS' group by source", p,
                rs -> { ok.put(rs.getString(1), ts(rs.getTimestamp(2))); });
        Map<String, Long> counts = new HashMap<>();
        jdbc.query("select source, count(*) from notice group by source", p, rs -> { counts.put(rs.getString(1), rs.getLong(2)); });

        List<SourceStatus> list = Arrays.stream(Source.values())
                .map(s -> new SourceStatus(s, s.label(), last.get(s.name()), ok.get(s.name()), counts.getOrDefault(s.name(), 0L)))
                .toList();
        return new Status(isRunning(), list);
    }

    @PostMapping("/run")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, String>> run() {
        if (scheduledRunInProgress() || !running.compareAndSet(false, true)) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message", "이미 수집하고 있어요. 끝나면 다시 눌러 주세요"));
        }
        try {
            executor.execute(() -> {
                try {
                    if (!collection.collectAll()) {
                        log.warn("지금 수집: 정기 수집이 돌고 있어 건너뜀");
                    }
                } catch (RuntimeException e) {
                    log.error("지금 수집 실패", e);
                } finally {
                    running.set(false);
                }
            });
        } catch (RuntimeException e) {
            running.set(false);
            throw e;
        }
        return ResponseEntity.accepted().body(Map.of("message", "수집을 시작했어요"));
    }

    private boolean isRunning() {
        return running.get() || scheduledRunInProgress();
    }

    private boolean scheduledRunInProgress() {
        Long n = jdbc.queryForObject("select count(*) from collection_run where status = 'RUNNING' and started_at > :since",
                new MapSqlParameterSource("since", Timestamp.from(clock.instant().minus(STALE))), Long.class);
        return n != null && n > 0;
    }

    private static Instant ts(Timestamp t) {
        return t == null ? null : t.toInstant();
    }
}
