package kr.aicoschool.bid.rule;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class KeywordSuggestTest {

    @Test
    void 그_말이_든_제목에서_같이_나오는_말을_흔한_말보다_먼저() {
        List<String> titles = List.of(
                "2027 초등 코딩 캠프 운영 용역", "중학교 코딩 로봇 교육 용역", "코딩 로봇 체험 프로그램 운영",
                "청사 청소 용역", "시설 경비 용역", "도로 보수 용역", "AI 코딩교육 캠프");
        var s = KeywordSuggest.rank(titles, List.of("코딩"), Set.of("캠프"), 10);
        assertThat(s).extracting(KeywordSuggest.Suggestion::word).contains("로봇").doesNotContain("캠프", "용역", "코딩교육", "운영");
        assertThat(s.getFirst().word()).isEqualTo("로봇");
        assertThat(s.getFirst().count()).isEqualTo(2);
    }

    @Test
    void 한_번만_나온_말은_빼고_숫자는_말로_안_친다() {
        var s = KeywordSuggest.rank(List.of("2027년 코딩 메이커 교실", "코딩 드론 교실"), List.of("코딩"), Set.of(), 10);
        assertThat(s).extracting(KeywordSuggest.Suggestion::word).containsExactly("교실");
        assertThat(KeywordSuggest.tokens("2027년 AI·SW 교육")).containsExactly("AI", "SW", "교육");
    }
}
