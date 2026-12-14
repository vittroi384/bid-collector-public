package kr.aicoschool.bid.web;

import kr.aicoschool.bid.notice.Tags;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ContractMethodTest {

    @Test
    void 나라장터_원본의_계약방법과_낙찰방법을_보여준다() {
        String raw = "{\"cntrctCnclsMthdNm\":\"수의계약\",\"sucsfbidMthdNm\":\"소액수의견적(2인 이상 견적 제출)\"}";
        assertThat(NoticeController.contractMethod(raw, List.of()))
                .isEqualTo("수의계약 · 소액수의견적(2인 이상 견적 제출)");
    }

    @Test
    void 원본에_없으면_표시로_짐작하고_그것도_없으면_비운다() {
        assertThat(NoticeController.contractMethod("<xml/>", List.of(Tags.SMALL_CONTRACT))).isEqualTo("소액 수의");
        assertThat(NoticeController.contractMethod("{}", List.of(Tags.HARD))).isEqualTo("사전심사·협상 등");
        assertThat(NoticeController.contractMethod("{\"a\":1}", List.of())).isNull();
    }
}
