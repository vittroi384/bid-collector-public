package kr.aicoschool.bid.saved;

import kr.aicoschool.bid.web.NoticeQuery;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ListFilterTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 14);

    @Test
    void 비운_조건은_화면_기본값과_같다() {
        var f = ListFilter.empty().toQuery(TODAY, 0, 30);
        assertThat(f.sort()).isEqualTo(NoticeQuery.Sort.RECOMMEND);
        assertThat(f.openOnly()).isTrue();
        assertThat(f.includeExcluded()).isFalse();
        assertThat(f.tags()).isEmpty();
        assertThat(f.deadlineTo()).isNull();
        assertThat(f.hideLinkedPrespec()).isTrue();
        assertThat(f.collapseDuplicates()).isTrue();
    }

    @Test
    void 관련_공고만은_기본으로_켜지고_끈_것은_기억한다() {
        assertThat(ListFilter.empty().toQuery(TODAY, 0, 30).relevantOnly()).isTrue();   // 예전에 저장한 검색(값 없음)도 관련 공고만
        var off = new ListFilter(null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, false).normalized();
        assertThat(off.relevantOnly()).isFalse();
        assertThat(off.toQuery(TODAY, 0, 30).relevantOnly()).isFalse();
    }

    @Test
    void 마감_임박은_오늘부터_7일_더_이른_끝날이_있으면_그것() {
        var soon = new ListFilter(null, "DEADLINE", true, null, null, null, null, null, null, null, null, null, null, null, null);
        assertThat(soon.toQuery(TODAY, 0, 30).deadlineTo()).isEqualTo(LocalDate.of(2026, 12, 21));
        var earlier = new ListFilter(null, null, true, null, null, null, null, null, null, null, null, null, LocalDate.of(2026, 12, 16), null, null);
        assertThat(earlier.toQuery(TODAY, 0, 30).deadlineTo()).isEqualTo(LocalDate.of(2026, 12, 16));
    }

    @Test
    void 정리하면_빈_글자와_빈_목록은_null_이상한_정렬은_추천순() {
        var n = new ListFilter("  ", "WRONG", false, true, null, null, null, null, List.of(" 강원제한 ", "", "강원제한"), List.of(), null, null, null, false, null).normalized();
        assertThat(n.q()).isNull();
        assertThat(n.soon()).isNull();
        assertThat(n.mine()).isTrue();
        assertThat(n.tag()).containsExactly("강원제한");
        assertThat(n.category()).isNull();
        assertThat(n.hideLinkedPrespec()).isFalse();   // 끈 것은 기억
        assertThat(n.toQuery(TODAY, 0, 30).hideLinkedPrespec()).isFalse();
        assertThat(n.toQuery(TODAY, 0, 30).sort()).isEqualTo(NoticeQuery.Sort.RECOMMEND);
    }
}
