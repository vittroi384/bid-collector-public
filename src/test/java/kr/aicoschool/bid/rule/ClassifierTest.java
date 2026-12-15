package kr.aicoschool.bid.rule;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ClassifierTest {

    private final Classifier classifier = new Classifier(List.of(
            KeywordRule.exclude("청소"),
            KeywordRule.exclude("건축공사"),
            KeywordRule.category("AI교육", "AI"),
            KeywordRule.category("AI교육", "코딩"),
            KeywordRule.category("영상제작", "홍보영상"),
            KeywordRule.category("행사운영", "축제"),
            KeywordRule.category("AI교육", "진로")));

    @Test
    void 두_글자_이하_한글_키워드는_띄어쓰기를_건너서_안_맞는다() {
        assertThat(classifier.classify("강진 로컬테마상권 지원사업").categories()).isEmpty();
        assertThat(classifier.classify("초등 진로교육 운영").categories()).containsExactly("AI교육");
        assertThat(classifier.classify("2026 겨울 축제 운영").categories()).containsExactly("행사운영");
        assertThat(classifier.classify("겨울 축 제").categories()).isEmpty();
        // 3글자 이상은 그대로 띄어쓰기 무시
        assertThat(classifier.classify("관광 홍보 영상 제작").categories()).containsExactly("영상제작");
    }

    @Test
    void 분야는_여러_개가_붙는다() {
        var r = classifier.classify("2026 강릉 AI 코딩 축제 운영 용역");
        assertThat(r.excluded()).isFalse();
        assertThat(r.categories()).containsExactly("AI교육", "행사운영");
    }

    @Test
    void 띄어쓰기와_대소문자를_무시한다() {
        assertThat(classifier.classify("관광 홍보 영상 제작").categories()).containsExactly("영상제작");
        assertThat(classifier.classify("생성형 ai 활용 교육").categories()).containsExactly("AI교육");
    }

    @Test
    void 영문_키워드는_단어_안에_숨은_것은_안_맞는다() {
        assertThat(classifier.classify("e-Mail 시스템 유지보수").categories()).isEmpty();
        assertThat(classifier.classify("AI교육 강사 모집").categories()).containsExactly("AI교육");
    }

    @Test
    void 제외가_분야보다_먼저다() {
        var r = classifier.classify("AI교육장 청소 용역");
        assertThat(r.excluded()).isTrue();
        assertThat(r.excludedBy()).isEqualTo("청소");
        assertThat(r.categories()).isEmpty();
    }

    @Test
    void 공사_하나로는_빠지지_않는다() {
        // '한국관광공사' 가 제외되면 안 됨 → 제외 키워드는 '건축공사' 처럼 구체적으로
        assertThat(classifier.classify("한국관광공사 홍보영상 제작").excluded()).isFalse();
        assertThat(classifier.classify("○○초 건축공사").excluded()).isTrue();
    }
}
