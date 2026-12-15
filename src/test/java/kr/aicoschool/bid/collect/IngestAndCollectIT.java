package kr.aicoschool.bid.collect;

import kr.aicoschool.bid.TestcontainersConfiguration;
import kr.aicoschool.bid.config.BidProperties;
import kr.aicoschool.bid.notice.Notice;
import kr.aicoschool.bid.notice.NoticeDraft;
import kr.aicoschool.bid.notice.NoticeRepository;
import kr.aicoschool.bid.notice.Source;
import kr.aicoschool.bid.rule.KeywordRule;
import kr.aicoschool.bid.rule.KeywordRuleRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/** 진짜 PostgreSQL(도커)로: 중복 막기, 정정 감지, 다시 분류, 출처 실패 격리, 구간 이어 받기. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class IngestAndCollectIT {

    @Autowired IngestService ingest;
    @Autowired NoticeRepository notices;
    @Autowired CollectionRunRepository runs;
    @Autowired KeywordRuleRepository rules;
    @Autowired BidProperties props;

    @BeforeEach
    void clean() {
        notices.deleteAll();
        runs.deleteAll();
    }

    private static NoticeDraft draft(String key, String title) {
        return new NoticeDraft(Source.G2B, key, title, "기관", null, "용역", null,
                Instant.parse("2026-12-14T00:00:00Z"), null, "https://x/" + key, null, "{}", List.of());
    }

    @Test
    void 같은_공고를_두_번_받아도_한_건() {
        var first = ingest.ingest(List.of(draft("A-000", "AI 교육 운영"), draft("B-000", "홍보 영상 제작")));
        var again = ingest.ingest(List.of(draft("A-000", "AI 교육 운영"), draft("B-000", "홍보 영상 제작")));
        assertThat(first.inserted()).isEqualTo(2);
        assertThat(again.inserted()).isZero();
        assertThat(again.updated()).isZero();
        assertThat(notices.count()).isEqualTo(2);
    }

    @Test
    void 한_묶음_안의_중복도_한_건() {
        var c = ingest.ingest(List.of(draft("A-000", "옛 제목"), draft("A-000", "새 제목")));
        assertThat(c.inserted()).isEqualTo(1);
        assertThat(notices.findAll()).extracting(Notice::getTitle).containsExactly("새 제목");
    }

    @Test
    void 제목이_바뀌면_정정으로_센다() {
        ingest.ingest(List.of(draft("A-000", "AI 교육 운영")));
        var c = ingest.ingest(List.of(draft("A-000", "AI 교육 운영(정정)")));
        assertThat(c.updated()).isEqualTo(1);
    }

    @Test
    void 첫_키워드로_분류된다() {
        ingest.ingest(List.of(draft("A-000", "2026 인공지능 코딩 캠프 운영"), draft("B-000", "본관 청소 용역")));
        Notice a = notices.findBySourceAndSourceKeyIn(Source.G2B, List.of("A-000")).getFirst();
        Notice b = notices.findBySourceAndSourceKeyIn(Source.G2B, List.of("B-000")).getFirst();
        assertThat(a.getCategories()).containsExactly("AI교육");
        assertThat(b.isExcluded()).isTrue();
        assertThat(b.getExcludedBy()).isEqualTo("청소");
    }

    @Test
    void 키워드를_더하면_이미_모은_공고에_다시_적용된다() {
        ingest.ingest(List.of(draft("A-000", "도서관 서가 정리 용역")));
        KeywordRule added = rules.save(KeywordRule.exclude("서가"));
        try {
            assertThat(ingest.reclassifyAll()).isEqualTo(1);
            assertThat(notices.findAll().getFirst().isExcluded()).isTrue();
        } finally {
            rules.delete(added);
        }
    }

    /** 테스트용 출처: 정해 둔 공고를 주거나 일부러 실패한다. 받은 구간도 기록. */
    static class FakeCollector implements SourceCollector {
        final Source source;
        final boolean fail;
        final AtomicReference<CollectWindow> lastWindow = new AtomicReference<>();

        FakeCollector(Source source, boolean fail) {
            this.source = source;
            this.fail = fail;
        }

        public Source source() { return source; }
        public boolean enabled() { return true; }
        public boolean usesWindow() { return true; }

        public List<NoticeDraft> fetch(CollectWindow w) {
            lastWindow.set(w);
            if (fail) {
                throw new IllegalStateException("일부러 실패");
            }
            return List.of(new NoticeDraft(source, "K-1", "AI 교육", null, null, null, null, null, null, null, null, "{}", List.of()));
        }
    }

    @Test
    void 한_출처가_실패해도_나머지는_저장되고_실패한_구간은_다음에_다시_받는다() {
        var broken = new FakeCollector(Source.KOCCA, true);
        var ok = new FakeCollector(Source.KSTARTUP, false);
        Instant t1 = Instant.parse("2026-12-14T00:00:00Z");
        var service = new CollectionService(new ArrayList<>(List.of(broken, ok)), ingest, runs, props, Clock.fixed(t1, ZoneOffset.UTC));

        assertThat(service.collectAll()).isTrue();
        assertThat(notices.count()).isEqualTo(1); // 실패한 출처 때문에 다른 출처가 막히지 않음
        assertThat(runs.findAll()).extracting(CollectionRun::getStatus)
                .containsExactlyInAnyOrder(CollectionRun.Status.FAILED, CollectionRun.Status.SUCCESS);

        Instant t2 = t1.plus(Duration.ofHours(6));
        var later = new CollectionService(new ArrayList<>(List.of(broken, ok)), ingest, runs, props, Clock.fixed(t2, ZoneOffset.UTC));
        later.collectAll();

        // 성공한 출처: 직전 끝 - 60분부터 이어 받음
        assertThat(ok.lastWindow.get().from()).isEqualTo(t1.minus(Duration.ofMinutes(60)));
        // 실패한 출처: 성공 기록이 없으니 처음처럼 7일 전부터 다시
        assertThat(broken.lastWindow.get().from()).isEqualTo(t2.minus(Duration.ofDays(7)));
    }

    @Test
    void 오래_비었으면_한_번에_7일씩만_받고_다음_정각에_이어_받는다() {
        var ok = new FakeCollector(Source.KSTARTUP, false);
        Instant t = Instant.parse("2026-12-14T00:00:00Z");
        Instant lastTo = t.minus(Duration.ofDays(20));
        CollectionRun old = CollectionRun.start(Source.KSTARTUP, new CollectWindow(lastTo.minus(Duration.ofHours(1)), lastTo), lastTo);
        old.succeed(0, 0, 0, lastTo);
        runs.save(old);

        new CollectionService(new ArrayList<>(List.of(ok)), ingest, runs, props, Clock.fixed(t, ZoneOffset.UTC)).collectAll();
        Instant from = lastTo.minus(Duration.ofMinutes(60));
        assertThat(ok.lastWindow.get()).isEqualTo(new CollectWindow(from, from.plus(Duration.ofDays(7))));

        Instant t2 = t.plus(Duration.ofHours(1));
        new CollectionService(new ArrayList<>(List.of(ok)), ingest, runs, props, Clock.fixed(t2, ZoneOffset.UTC)).collectAll();
        Instant from2 = from.plus(Duration.ofDays(7)).minus(Duration.ofMinutes(60));
        assertThat(ok.lastWindow.get().from()).isEqualTo(from2);
    }

    @Test
    void 수집_도중_꺼져_남은_기록은_다시_뜰_때_중단으로_닫는다() {
        Instant t = Instant.parse("2026-12-14T00:00:00Z");
        runs.save(CollectionRun.start(Source.G2B, new CollectWindow(t.minus(Duration.ofDays(7)), t), t));
        var service = new CollectionService(List.of(), ingest, runs, props, Clock.fixed(t.plus(Duration.ofMinutes(30)), ZoneOffset.UTC));
        service.closeInterrupted();
        assertThat(runs.findAll()).extracting(CollectionRun::getStatus).containsExactly(CollectionRun.Status.FAILED);
        assertThat(runs.findAll().get(0).getMessage()).contains("다시 시작");
    }

    @Test
    void 키가_없으면_건너뛴_기록만_남긴다() {
        SourceCollector noKey = new FakeCollector(Source.GOV24, false) {
            @Override public boolean enabled() { return false; }
        };
        var service = new CollectionService(List.of(noKey), ingest, runs, props, Clock.systemUTC());
        service.collectAll();
        assertThat(runs.findAll()).extracting(CollectionRun::getStatus).containsExactly(CollectionRun.Status.SKIPPED);
        assertThat(notices.count()).isZero();
    }
}
