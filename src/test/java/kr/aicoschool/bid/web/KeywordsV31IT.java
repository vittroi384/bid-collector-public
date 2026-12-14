package kr.aicoschool.bid.web;

import kr.aicoschool.bid.rule.Classifier;
import kr.aicoschool.bid.rule.KeywordRuleRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 마이그레이션된 규칙(V2·V5·V31·V32)이 실제로 분류에 쓰이는지 확인.
 * 공개판: 키워드는 예시 값이라 예시 키워드로 본다. 실제 운영 목록은 비공개.
 */
class KeywordsV31IT extends WebTestBase {

    @Autowired KeywordRuleRepository rules;

    private Classifier.Result classify(String title) {
        return new Classifier(rules.findAllByOrderByIdAsc()).classify(title);
    }

    @Test
    void 마이그레이션된_분야_키워드가_제목을_잡는다() {
        assertThat(classify("2027년 온라인 이러닝 콘텐츠 운영").categories()).contains("교육운영");
        assertThat(classify("2027년 LMS 유지관리 용역").categories()).contains("SW구축");
        assertThat(classify("2026 성과확산 세미나 위탁 운영").categories()).contains("행사운영");
        assertThat(classify("초등 코딩 특강 운영").categories()).containsExactly("AI교육", "교육운영");
    }

    @Test
    void 마이그레이션된_제외_키워드는_분야보다_먼저() {
        for (String title : new String[]{
                "2027년 승강기 유지보수 관리용역",
                "2027학년도 ○○중학교 교복 학교주관구매 입찰 공고",
                "행사장 폐기물 처리 용역",
                "2026 축제장 청소 용역"}) {
            assertThat(classify(title).excluded()).as(title).isTrue();
        }
    }

    @Test
    void 없는_말은_분야_없음() {
        var r = classify("2027 시퀀싱 및 올리고 합성 연간 단가계약");
        assertThat(r.excluded()).isFalse();
        assertThat(r.categories()).isEmpty();
        // 영문 키워드는 낱말 경계: LMS 가 다른 영문 낱말 속에서 잡히지 않는다
        assertThat(classify("FILMS 상영회 대관").categories()).isEmpty();
    }
}
