package kr.aicoschool.bid.collect.detail;

import kr.aicoschool.bid.config.BidProperties;
import kr.aicoschool.bid.notice.Notice;
import kr.aicoschool.bid.notice.NoticeDraft;
import kr.aicoschool.bid.notice.NoticeRepository;
import kr.aicoschool.bid.notice.Source;
import kr.aicoschool.bid.notice.Tags;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 상세 쪽을 언제 읽고 언제 안 읽는지(새 공고·마감일 없는 공고만, 한도, 실패해도 계속). */
class DetailDeadlinesTest {

    private static final Instant NOW = Instant.parse("2026-12-14T03:00:00Z");
    private static final Instant DEADLINE = Instant.parse("2027-01-06T08:00:00Z");

    private final NoticeRepository repo = mock(NoticeRepository.class);
    private final DetailDeadlines details = new DetailDeadlines(repo,
            new BidProperties(ZoneId.of("Asia/Seoul"), new BidProperties.Collect("", 7, 60), new BidProperties.Keys("", "", "")),
            Clock.fixed(NOW, ZoneId.of("UTC")));
    private final List<String> reads = new ArrayList<>();

    private static NoticeDraft draft(String key, String title, Instant posted) {
        return new NoticeDraft(Source.GWTP, key, title, "강원테크노파크", null, "모집공고", "강원", posted, null,
                "https://www.gwtp.or.kr/gwtp/bbsNew_view.php?bbs_data=" + key, null, "<tr/>", List.of());
    }

    private void stored(Notice... notices) {
        when(repo.findBySourceAndSourceKeyIn(eq(Source.GWTP), any())).thenReturn(List.of(notices));
    }

    private DetailDeadlines.Reader reader(DetailDeadlines.Detail result) {
        return d -> {
            reads.add(d.sourceKey());
            return result;
        };
    }

    @Test
    void 새_공고는_상세_쪽을_읽어_마감일을_넣는다() {
        stored();
        List<NoticeDraft> out = details.fill(List.of(draft("a", "공고", NOW.minus(Duration.ofDays(1)))),
                reader(new DetailDeadlines.Detail(null, DEADLINE)));
        assertThat(reads).containsExactly("a");
        assertThat(out.getFirst().deadlineAt()).isEqualTo(DEADLINE);
    }

    @Test
    void 마감일이_저장된_공고는_다시_읽지_않고_저장값을_넣는다() {
        NoticeDraft withDeadline = new NoticeDraft(Source.GWTP, "a", "공고", "강원테크노파크", null, "모집공고", "강원",
                NOW, DEADLINE, "https://x", null, "<tr/>", List.of());
        stored(Notice.from(withDeadline, NOW));
        List<NoticeDraft> out = details.fill(List.of(draft("a", "공고", NOW)), reader(new DetailDeadlines.Detail(null, null)));
        assertThat(reads).isEmpty();
        // 저장값을 그대로 넣어야 Notice.apply 가 null 로 덮어쓰지 않는다
        assertThat(out.getFirst().deadlineAt()).isEqualTo(DEADLINE);
    }

    @Test
    void 마감일이_없는_저장_공고는_다시_읽는다() {
        stored(Notice.from(draft("a", "공고", NOW), NOW));
        details.fill(List.of(draft("a", "공고", NOW)), reader(new DetailDeadlines.Detail(null, null)));
        assertThat(reads).containsExactly("a");
    }

    @Test
    void 게시한_지_3일_넘은_공고는_읽지_않는다() {
        // 마감일을 못 찾은 공고를 끝없이 다시 읽지 않게: 3일 지나면 그만(6시간에 한 번이라 12번쯤)
        stored(Notice.from(draft("old", "공고", NOW), NOW));
        details.fill(List.of(draft("d2", "공고", NOW.minus(Duration.ofDays(2)))), reader(new DetailDeadlines.Detail(null, null)));
        assertThat(reads).containsExactly("d2");
        List<NoticeDraft> out = details.fill(List.of(draft("old", "공고", NOW.minus(Duration.ofDays(4)))),
                reader(new DetailDeadlines.Detail(null, DEADLINE)));
        assertThat(reads).containsExactly("d2");
        assertThat(out.getFirst().deadlineAt()).isNull();
    }

    @Test
    void 한_번에_읽는_수에_한도가_있다() {
        stored();
        List<NoticeDraft> drafts = IntStream.range(0, DetailDeadlines.MAX_READS + 5)
                .mapToObj(i -> draft("k" + i, "공고", NOW)).toList();
        details.fill(drafts, reader(new DetailDeadlines.Detail(null, null)));
        assertThat(reads).hasSize(DetailDeadlines.MAX_READS);
    }

    @Test
    void 읽기가_실패해도_나머지는_계속하고_마감일은_비운다() {
        stored();
        List<NoticeDraft> out = details.fill(List.of(draft("bad", "공고", NOW), draft("ok", "공고", NOW)), d -> {
            if (d.sourceKey().equals("bad")) {
                throw new IllegalStateException("503");
            }
            return new DetailDeadlines.Detail(null, DEADLINE);
        });
        assertThat(out).extracting(NoticeDraft::deadlineAt).containsExactly(null, DEADLINE);
    }

    @Test
    void 읽기가_실패하면_제목의_마감을_쓴다() {
        stored();
        List<NoticeDraft> out = details.fill(List.of(draft("a", "스마트공장 모집 공고(~27년 1월 6일 마감)", NOW)), d -> {
            throw new IllegalStateException("시간 초과");
        });
        assertThat(out.getFirst().deadlineAt()).isEqualTo(Instant.parse("2027-01-06T14:59:59Z"));
    }

    @Test
    void 같은_공고가_두_번_나오면_한_번만_읽는다() {
        stored();
        List<NoticeDraft> out = details.fill(List.of(draft("a", "공고", NOW), draft("a", "공고", NOW)),
                reader(new DetailDeadlines.Detail(null, DEADLINE)));
        assertThat(reads).containsExactly("a");
        assertThat(out).extracting(NoticeDraft::deadlineAt).containsExactly(DEADLINE, DEADLINE);
    }

    @Test
    void 잘린_제목은_상세_쪽의_전체_제목으로() {
        stored();
        String full = "2026년 강원 ICT 중소기업 정보보호 지원사업 수요기업 모집 (재)공고 (공급제품 확대)";
        List<NoticeDraft> out = details.fill(List.of(draft("a", "2026년 강원 ICT 중소기업 정보보호 지원사업 수요기업 모집 (재)공고 (공급제품 ..", NOW)),
                reader(new DetailDeadlines.Detail(full, null)));
        assertThat(out.getFirst().title()).isEqualTo(full);
    }

    @Test
    void 저장된_전체_제목은_다시_읽지_않아도_유지() {
        String full = "아주 긴 공고 제목 끝까지";
        NoticeDraft saved = new NoticeDraft(Source.GWTP, "a", full, "강원테크노파크", null, "모집공고", "강원",
                NOW, DEADLINE, "https://x", null, "<tr/>", List.of());
        stored(Notice.from(saved, NOW));
        List<NoticeDraft> out = details.fill(List.of(draft("a", "아주 긴 공고 ..", NOW)), reader(null));
        assertThat(out.getFirst().title()).isEqualTo(full);
    }

    @Test
    void 다른_제목이면_바꾸지_않는다() {
        assertThat(DetailDeadlines.keepFullTitle("모집 공고 ..", "전혀 다른 제목")).isEqualTo("모집 공고 ..");
        assertThat(DetailDeadlines.keepFullTitle("잘리지 않은 제목", "잘리지 않은 제목 더 긴 것")).isEqualTo("잘리지 않은 제목");
    }

    // ── OCR 로 찾은 마감일 표시 ──

    @Test
    void OCR_로_찾은_마감일은_마감_확인_필요_표시와_출처를_남긴다() {
        stored();
        List<NoticeDraft> out = details.fill(List.of(draft("a", "공고", NOW)), reader(new DetailDeadlines.Detail(null, DEADLINE, true)));
        assertThat(out.getFirst().deadlineAt()).isEqualTo(DEADLINE);
        assertThat(out.getFirst().tags()).contains(Tags.DEADLINE_CHECK);
        assertThat(out.getFirst().raw()).contains("OCR");
    }

    @Test
    void 글에서_찾은_마감일은_표시하지_않는다() {
        stored();
        List<NoticeDraft> out = details.fill(List.of(draft("a", "공고", NOW)), reader(new DetailDeadlines.Detail(null, DEADLINE)));
        assertThat(out.getFirst().tags()).doesNotContain(Tags.DEADLINE_CHECK);
        assertThat(out.getFirst().raw()).isEqualTo("<tr/>");
    }

    @Test
    void 저장된_OCR_마감일의_표시는_다시_읽지_않아도_유지() {
        NoticeDraft saved = new NoticeDraft(Source.GWTP, "a", "공고", "강원테크노파크", null, "모집공고", "강원",
                NOW, DEADLINE, "https://x", null, "<tr/>", List.of(Tags.DEADLINE_CHECK));
        stored(Notice.from(saved, NOW));
        List<NoticeDraft> out = details.fill(List.of(draft("a", "공고", NOW)), reader(null));
        assertThat(reads).isEmpty();
        assertThat(out.getFirst().tags()).containsExactly(Tags.DEADLINE_CHECK);
        assertThat(out.getFirst().deadlineAt()).isEqualTo(DEADLINE);
    }

    @Test
    void 같은_공고가_두_번_나와도_OCR_표시는_둘_다() {
        stored();
        List<NoticeDraft> out = details.fill(List.of(draft("a", "공고", NOW), draft("a", "공고", NOW)),
                reader(new DetailDeadlines.Detail(null, DEADLINE, true)));
        assertThat(out).allMatch(d -> d.tags().contains(Tags.DEADLINE_CHECK));
    }

    @Test
    void 같은_공고의_상세_쪽은_6시간에_한_번만_다시_읽는다() {
        Instant[] now = {NOW};
        Clock moving = new Clock() {
            public ZoneId getZone() { return ZoneId.of("UTC"); }
            public Clock withZone(ZoneId zone) { return this; }
            public Instant instant() { return now[0]; }
        };
        DetailDeadlines hourly = new DetailDeadlines(repo,
                new BidProperties(ZoneId.of("Asia/Seoul"), new BidProperties.Collect("", 7, 60), new BidProperties.Keys("", "", "")),
                moving);
        stored(Notice.from(draft("a", "공고", NOW), NOW));
        DetailDeadlines.Reader none = reader(new DetailDeadlines.Detail(null, null));
        for (int h = 0; h <= 12; h++) {           // 1시간마다 13번 수집
            now[0] = NOW.plus(Duration.ofHours(h));
            hourly.fill(List.of(draft("a", "공고", NOW)), none);
        }
        assertThat(reads).hasSize(3);             // 0시·6시·12시
    }
}
