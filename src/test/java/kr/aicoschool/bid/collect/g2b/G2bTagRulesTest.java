package kr.aicoschool.bid.collect.g2b;

import kr.aicoschool.bid.notice.Tags;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 필드 값은 참고문서(docs/sources-extra.md A-2)의 설명·샘플값으로 만든 예시. 실제 응답 아님.
 * 단 "수의계약", "소액수의견적-소액수의견적(2인 이상 견적 제출)", Y/N 과 빈 문자열("")은 실제 응답(2026-12-14)에서 본 값.
 */
class G2bTagRulesTest {

    private final JsonMapper json = JsonMapper.builder().build();

    private List<String> tags(String item) {
        return G2bTagRules.tags(json.readTree(item));
    }

    @Test
    void 수의계약은_소액수의() {
        assertThat(tags("{\"cntrctCnclsMthdNm\":\"수의계약\"}")).containsExactly(Tags.SMALL_CONTRACT);
    }

    @Test
    void 낙찰방법에_소액수의가_있으면_소액수의() {
        assertThat(tags("{\"cntrctCnclsMthdNm\":\"제한경쟁\",\"sucsfbidMthdNm\":\"소액수의견적-소액수의견적(2인 이상 견적 제출)\","
                + "\"dsgntCmptYn\":\"N\",\"pqEvalYn\":\"\",\"tpEvalYn\":\"\"}"))
                .containsExactly(Tags.SMALL_CONTRACT);
    }

    @Test
    void 일반경쟁_적격심사는_표시_없음() {
        assertThat(tags("{\"cntrctCnclsMthdNm\":\"일반경쟁\",\"sucsfbidMthdNm\":\"적격심사제\",\"pqEvalYn\":\"N\","
                + "\"dsgntCmptYn\":\"N\",\"tpEvalYn\":\"N\",\"intrbidYn\":\"N\",\"ntceInsttCd\":\"1234567\"}")).isEmpty();
    }

    @Test
    void 고난도_조건_하나하나() {
        assertThat(tags("{\"pqEvalYn\":\"Y\"}")).containsExactly(Tags.HARD);
        assertThat(tags("{\"dsgntCmptYn\":\"Y\"}")).containsExactly(Tags.HARD);
        assertThat(tags("{\"cntrctCnclsMthdNm\":\"지명경쟁\"}")).containsExactly(Tags.HARD);
        assertThat(tags("{\"tpEvalYn\":\"Y\"}")).containsExactly(Tags.HARD);
        assertThat(tags("{\"sucsfbidMthdNm\":\"협상에 의한 계약\"}")).containsExactly(Tags.HARD);
        assertThat(tags("{\"cntrctCnclsMthdNm\":\"제한경쟁(협상)\"}")).containsExactly(Tags.HARD);
        assertThat(tags("{\"intrbidYn\":\"Y\"}")).containsExactly(Tags.HARD);
    }

    @Test
    void GICA_기관코드는_공고기관이나_수요기관() {
        assertThat(tags("{\"ntceInsttCd\":\"B554784\"}")).containsExactly(Tags.GICA);
        assertThat(tags("{\"dminsttCd\":\"B554784\"}")).containsExactly(Tags.GICA);
        assertThat(tags("{\"ntceInsttCd\":\"B554785\"}")).isEmpty();
    }

    @Test
    void 여러_표시가_겹치면_정해진_순서로() {
        assertThat(tags("{\"cntrctCnclsMthdNm\":\"수의계약\",\"pqEvalYn\":\"Y\",\"dminsttCd\":\"B554784\"}"))
                .containsExactly(Tags.SMALL_CONTRACT, Tags.HARD, Tags.GICA);
    }
}
