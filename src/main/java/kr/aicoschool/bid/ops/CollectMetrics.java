package kr.aicoschool.bid.ops;

import io.micrometer.core.instrument.FunctionCounter;
import io.micrometer.core.instrument.FunctionTimer;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import kr.aicoschool.bid.notice.Source;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.TimeUnit;

/**
 * 수집 지표(Prometheus 이름):
 * - bid_collect_duration_seconds_count/_sum{source}   끝난 수집 횟수·걸린 시간 합(평균 = sum / count)
 * - bid_collect_runs_total{source,status}             SUCCESS·FAILED·SKIPPED 횟수(실패 수 = status="FAILED")
 * - bid_collect_fetched_total / bid_collect_inserted_total{source}
 * - bid_collect_last_fetched / bid_collect_last_inserted{source}   마지막 수집 한 번
 * - bid_collect_last_failed{source}                   마지막 수집이 실패면 1
 * - bid_collect_last_success_age_seconds{source}      마지막 성공에서 지난 시간(성공 없으면 비어 있음)
 * - bid_collect_api_errors_total{source,code}         실패한 수집의 공공 API 오류 코드별 횟수
 * 값은 collection_run 표에서 읽고 15초 동안 재사용한다(긁을 때마다 DB 를 여러 번 부르지 않게).
 */
@Component
public class CollectMetrics implements MeterBinder {

    private static final Logger log = LoggerFactory.getLogger(CollectMetrics.class);
    static final Duration CACHE = Duration.ofSeconds(15);
    private static final List<String> STATUSES = List.of("SUCCESS", "FAILED", "SKIPPED");

    private record Snapshot(Instant at, Map<Source, CollectHealth.SourceState> latest, Map<Source, CollectHealth.Totals> totals,
                            Map<Source, Map<String, Long>> errors) {
    }

    private final CollectHealth health;
    private final Clock clock;
    private volatile Snapshot snap;
    private MeterRegistry registry;
    private final Set<String> errorMeters = new HashSet<>();

    public CollectMetrics(CollectHealth health, Clock clock) {
        this.health = health;
        this.clock = clock;
    }

    @Override
    public void bindTo(MeterRegistry registry) {
        this.registry = registry;
        for (Source s : Source.values()) {
            String src = s.name();
            FunctionTimer.builder("bid.collect.duration", this,
                            m -> m.totals(s).finishedRuns(), m -> m.totals(s).durationSeconds(), TimeUnit.SECONDS)
                    .description("끝난 수집 횟수와 걸린 시간").tag("source", src).register(registry);
            for (String st : STATUSES) {
                FunctionCounter.builder("bid.collect.runs", this, m -> m.totals(s).runsByStatus().getOrDefault(st, 0L))
                        .description("수집 횟수(상태별)").tags("source", src, "status", st).register(registry);
            }
            FunctionCounter.builder("bid.collect.fetched", this, m -> m.totals(s).fetched())
                    .description("받은 공고 수 누적").tag("source", src).register(registry);
            FunctionCounter.builder("bid.collect.inserted", this, m -> m.totals(s).inserted())
                    .description("새로 넣은 공고 수 누적").tag("source", src).register(registry);
            Gauge.builder("bid.collect.last.fetched", this, m -> m.last(s).map(x -> (double) x.lastFetched()).orElse(Double.NaN))
                    .tag("source", src).register(registry);
            Gauge.builder("bid.collect.last.inserted", this, m -> m.last(s).map(x -> (double) x.lastInserted()).orElse(Double.NaN))
                    .tag("source", src).register(registry);
            Gauge.builder("bid.collect.last.failed", this, m -> m.last(s).map(x -> "FAILED".equals(x.lastStatus()) ? 1.0 : 0.0).orElse(Double.NaN))
                    .description("마지막 수집이 실패면 1").tag("source", src).register(registry);
            Gauge.builder("bid.collect.last.success.age", this, m -> m.successAge(s))
                    .description("마지막 성공에서 지난 시간").baseUnit("seconds").tag("source", src).register(registry);
        }
    }

    CollectHealth.Totals totals(Source s) {
        CollectHealth.Totals t = snapshot().totals().get(s);
        return t != null ? t : new CollectHealth.Totals(Map.of(), 0, 0, 0, 0);
    }

    Optional<CollectHealth.SourceState> last(Source s) {
        return Optional.ofNullable(snapshot().latest().get(s));
    }

    double successAge(Source s) {
        return last(s).map(CollectHealth.SourceState::lastSuccessAt)
                .map(t -> Duration.between(t, clock.instant()).toMillis() / 1000.0).orElse(Double.NaN);
    }

    private long errorCount(Source s, String code) {
        return snapshot().errors().getOrDefault(s, Map.of()).getOrDefault(code, 0L);
    }

    /** 15초 안에 읽은 값이 있으면 그대로. DB 를 못 읽으면 직전 값을 쓴다. */
    synchronized Snapshot snapshot() {
        Instant now = clock.instant();
        if (snap != null && snap.at().plus(CACHE).isAfter(now)) {
            return snap;
        }
        try {
            snap = new Snapshot(now, health.latest(), health.totals(), health.errorCodes());
            registerErrorMeters(snap.errors());
        } catch (RuntimeException e) {
            log.warn("수집 지표를 읽지 못했어요: {}", e.getMessage());
            if (snap == null) {
                snap = new Snapshot(now, Map.of(), Map.of(), Map.of());
            }
        }
        return snap;
    }

    /** 다음 읽기 때 DB 에서 새로 읽게(테스트용) */
    synchronized void forget() {
        snap = null;
    }

    /** 오류 코드는 미리 알 수 없어서 처음 보일 때 지표를 만든다. */
    private void registerErrorMeters(Map<Source, Map<String, Long>> errors) {
        if (registry == null) {
            return;
        }
        errors.forEach((s, codes) -> codes.keySet().forEach(code -> {
            if (errorMeters.add(s.name() + "|" + code)) {
                FunctionCounter.builder("bid.collect.api.errors", this, m -> m.errorCount(s, code))
                        .description("공공 API 오류(코드별)").tags("source", s.name(), "code", code).register(registry);
            }
        }));
    }
}
