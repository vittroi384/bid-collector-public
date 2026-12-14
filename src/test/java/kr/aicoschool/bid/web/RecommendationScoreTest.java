package kr.aicoschool.bid.web;

import kr.aicoschool.bid.notice.Tags;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RecommendationScoreTest {

    private static final Instant NOW = Instant.parse("2026-12-14T00:00:00Z");
    private static final Instant SOON = NOW.plus(Duration.ofDays(5));

    private static int score(List<String> tags, List<String> cats) {
        return RecommendationScore.of(tags, cats, SOON, NOW).points();
    }

    @Test
    void 강원제한과_소액수의는_올리고_고난도는_내린다() {
        int plain = score(List.of(), List.of());
        assertThat(score(List.of(Tags.GANGWON_ONLY), List.of())).isEqualTo(plain + RecommendationScore.GANGWON_ONLY);
        assertThat(score(List.of(Tags.SMALL_CONTRACT), List.of())).isEqualTo(plain + RecommendationScore.SMALL_CONTRACT);
        assertThat(score(List.of(Tags.HARD), List.of())).isLessThan(plain);
    }

    @Test
    void 붙은_표시와_분야만큼_더한다() {
        // 공개판: 가중치는 예시 값이라 순서가 아니라 더하는 방식을 본다
        int plain = score(List.of(), List.of());
        assertThat(score(List.of(Tags.GANGWON_ONLY, Tags.SMALL_CONTRACT), List.of()))
                .isEqualTo(plain + RecommendationScore.GANGWON_ONLY + RecommendationScore.SMALL_CONTRACT);
        assertThat(score(List.of(), List.of("AI교육"))).isEqualTo(plain + RecommendationScore.OUR_FIELD);
        // 분야가 여러 개여도 한 번만
        assertThat(score(List.of(), List.of("AI교육", "영상제작"))).isEqualTo(plain + RecommendationScore.OUR_FIELD);
        assertThat(score(List.of(Tags.HARD), List.of("AI교육")))
                .isEqualTo(plain + RecommendationScore.OUR_FIELD + RecommendationScore.HARD);
        assertThat(score(List.of(Tags.GICA, Tags.PRESPEC), List.of()))
                .isEqualTo(plain + RecommendationScore.GICA + RecommendationScore.PRESPEC);
    }

    @Test
    void 강원제한이면_강원은_두_번_더하지_않는다() {
        assertThat(score(List.of(Tags.GANGWON_ONLY, Tags.GANGWON), List.of()))
                .isEqualTo(score(List.of(Tags.GANGWON_ONLY), List.of()));
    }

    @Test
    void 마감이_지나면_맨_아래() {
        var closed = RecommendationScore.of(List.of(Tags.GANGWON_ONLY, Tags.SMALL_CONTRACT), List.of("AI교육"), NOW.minusSeconds(1), NOW);
        assertThat(closed.points()).isLessThan(score(List.of(Tags.HARD), List.of()));
        assertThat(closed.reasons()).contains("마감 지남");
    }

    @Test
    void 이유를_같이_준다() {
        var r = RecommendationScore.of(List.of(Tags.GANGWON_ONLY, Tags.HARD), List.of("영상제작"), null, NOW);
        assertThat(r.reasons()).containsExactly("강원 지역 제한", "우리 분야", "고난도 방식");
    }

    @Test
    void 강원교육은_더하고_소액수의와_같이면_더() {
        int plain = score(List.of(), List.of());
        int edu = score(List.of(Tags.GANGWON_EDU), List.of());
        assertThat(edu).isEqualTo(plain + RecommendationScore.GANGWON_EDU);
        assertThat(score(List.of(Tags.GANGWON_EDU, Tags.SMALL_CONTRACT), List.of()))
                .isEqualTo(plain + RecommendationScore.GANGWON_EDU + RecommendationScore.SMALL_CONTRACT + RecommendationScore.GANGWON_EDU_SMALL);
        // 강원교육이면 강원(지역 사업)은 두 번 더하지 않는다
        assertThat(score(List.of(Tags.GANGWON_EDU, Tags.GANGWON), List.of())).isEqualTo(edu);
    }

    @Test
    void 강원교육_추천_이유() {
        var r = RecommendationScore.of(List.of(Tags.SMALL_CONTRACT, Tags.GANGWON_EDU), List.of(), null, NOW);
        assertThat(r.reasons()).containsExactly("강원 교육 기관 발주", "소액 수의", "학교·교육청 소액 견적");
    }
}
