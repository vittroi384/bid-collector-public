package kr.aicoschool.bid.collect;

import kr.aicoschool.bid.TestcontainersConfiguration;
import kr.aicoschool.bid.config.BidProperties;
import kr.aicoschool.bid.notice.Source;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** 직접 저장하는 수집기(낙찰 결과)도 정기 수집이 같이 돌리고, 승인 전이면 건너뜀으로 남긴다. 다 돈 뒤 할 일도 부른다. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class StoringCollectorIT {

    @Autowired IngestService ingest;
    @Autowired CollectionRunRepository runs;
    @Autowired BidProperties props;

    @BeforeEach
    void clean() {
        runs.deleteAll();
    }

    static class Fake implements StoringCollector {
        final RuntimeException error;

        Fake(RuntimeException error) {
            this.error = error;
        }

        public Source source() { return Source.G2B_AWARD; }
        public boolean enabled() { return true; }
        public boolean usesWindow() { return true; }

        public IngestService.Counts collect(CollectWindow window) {
            if (error != null) throw error;
            return new IngestService.Counts(5, 3, 1);
        }
    }

    @Test
    void 저장한_건수가_기록된다() {
        var service = new CollectionService(new ArrayList<>(List.of(new Fake(null))), ingest, runs, props, Clock.systemUTC());
        service.collectAll();
        CollectionRun run = runs.findAll().getFirst();
        assertThat(run.getStatus()).isEqualTo(CollectionRun.Status.SUCCESS);
        assertThat(run.getFetched()).isEqualTo(5);
        assertThat(run.getInserted()).isEqualTo(3);
        assertThat(run.getUpdated()).isEqualTo(1);
    }

    @Test
    void 승인_전이면_건너뜀과_이유가_남고_구간은_안_옮긴다() {
        var service = new CollectionService(List.of(new Fake(new CollectSkipped("활용신청이 아직 승인되지 않았어요"))), ingest, runs, props, Clock.systemUTC());
        service.collectAll();
        CollectionRun run = runs.findAll().getFirst();
        assertThat(run.getStatus()).isEqualTo(CollectionRun.Status.SKIPPED);
        assertThat(run.getMessage()).contains("승인");
        assertThat(runs.findFirstBySourceAndStatusOrderByWindowToDesc(Source.G2B_AWARD, CollectionRun.Status.SUCCESS)).isEmpty();
    }

    @Test
    void 다_돈_뒤_할_일은_실패해도_수집은_끝난다() {
        AtomicInteger called = new AtomicInteger();
        var service = new CollectionService(List.of(new Fake(null)), ingest, runs, props, Clock.systemUTC());
        service.setAfterCollect(List.of(() -> { throw new IllegalStateException("일부러"); }, called::incrementAndGet));
        assertThat(service.collectAll()).isTrue();
        assertThat(called).hasValue(1);
    }
}
