package kr.aicoschool.bid.collect;

import kr.aicoschool.bid.config.BidProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 1시간마다 출처를 하나씩 돈다.
 * - 한 출처가 실패해도 다음 출처는 계속한다(출처별 기록이 따로 남음).
 * - 실패한 출처는 구간을 앞으로 옮기지 않는다 → 다음 수집이 같은 구간부터 다시 받는다(빠지는 공고 없음).
 * - 이전 수집이 아직 돌고 있으면 이번 것은 건너뛴다(서버 한 대 기준. 여러 대로 늘리면 DB 잠금으로 바꿔야 함).
 * - 한 번에 받는 구간은 최대 MAX_WINDOW. 첫 수집(30일 등)이나 오래 멈췄다 켜진 뒤에는 정각마다 이어 받아 따라잡는다
 *   → 한 출처가 몇십 분씩 붙잡고 있어 다른 출처가 밀리거나, 도중 재시작으로 처음부터 다시 받는 일을 줄인다.
 * - 앱이 수집 도중 꺼지면 그 기록은 다음에 뜰 때 "중단"으로 닫는다(구간은 안 옮겨서 다음 수집이 같은 곳부터 다시 받음).
 */
@Service
public class CollectionService {

    private static final Logger log = LoggerFactory.getLogger(CollectionService.class);
    static final Duration MAX_WINDOW = Duration.ofDays(7);

    private final List<SourceCollector> collectors;
    private final IngestService ingest;
    private final CollectionRunRepository runs;
    private final BidProperties props;
    private final Clock clock;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private List<AfterCollect> afterCollect = List.of();

    public CollectionService(List<SourceCollector> collectors, IngestService ingest,
                             CollectionRunRepository runs, BidProperties props, Clock clock) {
        this.collectors = collectors;
        this.ingest = ingest;
        this.runs = runs;
        this.props = props;
        this.clock = clock;
    }

    /** 다 돈 뒤 할 일들(없으면 빈 목록). 생성자를 그대로 두려고 따로 받는다. */
    @Autowired(required = false)
    void setAfterCollect(List<AfterCollect> afterCollect) {
        this.afterCollect = afterCollect;
    }

    /** 앞선 실행이 수집 도중 꺼져 "수집 중"으로 남은 기록을 닫는다. */
    @EventListener(ApplicationReadyEvent.class)
    public void closeInterrupted() {
        Instant now = clock.instant();
        for (CollectionRun r : runs.findByStatus(CollectionRun.Status.RUNNING)) {
            r.fail("앱이 다시 시작돼 중단됨(다음 수집에서 같은 구간부터 다시 받아요)", now);
            runs.save(r);
            log.warn("{} 수집 기록 {} 을 중단으로 닫음", r.getSource(), r.getId());
        }
    }

    @Scheduled(cron = "${bid.collect.cron}", zone = "${bid.zone}")
    public void scheduled() {
        collectAll();
    }

    /** 다 돌았으면 true, 이미 돌고 있어서 건너뛰었으면 false. */
    public boolean collectAll() {
        if (!running.compareAndSet(false, true)) {
            log.warn("이전 수집이 아직 돌고 있어 이번 수집은 건너뜀");
            return false;
        }
        try {
            for (SourceCollector c : collectors) {
                runOne(c);
            }
            for (AfterCollect a : afterCollect) {
                try {
                    a.afterCollect();
                } catch (RuntimeException e) {
                    log.error("수집 뒤 작업 실패: {}", a.getClass().getSimpleName(), e);
                }
            }
            return true;
        } finally {
            running.set(false);
        }
    }

    CollectionRun runOne(SourceCollector c) {
        Instant now = clock.instant();
        CollectWindow window = c.usesWindow() ? nextWindow(c, now) : null;
        CollectionRun run = CollectionRun.start(c.source(), window, now);
        if (!c.enabled()) {
            run.skip("인증키 없음", now);
            return runs.save(run);
        }
        runs.save(run);
        try {
            IngestService.Counts counts = c instanceof StoringCollector s ? s.collect(window) : ingest.ingest(c.fetch(window));
            run.succeed(counts.fetched(), counts.inserted(), counts.updated(), clock.instant());
            log.info("{} 수집: 받음 {}, 새로 {}, 바뀜 {}", c.source(), counts.fetched(), counts.inserted(), counts.updated());
        } catch (CollectSkipped e) {
            run.skip(trim(e.getMessage()), clock.instant());
            log.warn("{} 건너뜀: {}", c.source(), e.getMessage());
        } catch (RuntimeException e) {
            run.fail(trim(e.getMessage()), clock.instant());
            log.error("{} 수집 실패", c.source(), e);
        }
        return runs.save(run);
    }

    CollectWindow nextWindow(SourceCollector c, Instant now) {
        Instant from = runs.findFirstBySourceAndStatusOrderByWindowToDesc(c.source(), CollectionRun.Status.SUCCESS)
                .map(r -> r.getWindowTo().minus(Duration.ofMinutes(props.collect().overlapMinutes())))
                .orElse(now.minus(Duration.ofDays(props.collect().firstLookbackDays())));
        Instant capped = from.plus(MAX_WINDOW);
        return new CollectWindow(from, capped.isBefore(now) ? capped : now);
    }

    private static String trim(String s) {
        if (s == null) {
            return "알 수 없는 오류";
        }
        return s.length() > 1000 ? s.substring(0, 1000) : s;
    }
}
