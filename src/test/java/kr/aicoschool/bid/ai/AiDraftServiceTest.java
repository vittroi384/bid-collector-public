package kr.aicoschool.bid.ai;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 서식 표를 AI 에게 보여 주는 모양, 채울 만한 표 고르기, 파일 이름. */
class AiDraftServiceTest {

    private static HwpTool.Table table(HwpTool.Cell... cells) {
        return new HwpTool.Table(9, "<서식 3>", 2, 3, List.of(cells));
    }

    @Test
    void 이름표와_빈_칸이_같이_있는_표만_채울_만하다() {
        assertThat(AiDraftService.fillable(table(new HwpTool.Cell(0, 0, 1, 1, "상호"), new HwpTool.Cell(0, 1, 1, 1, "")))).isTrue();
        assertThat(AiDraftService.fillable(table(new HwpTool.Cell(0, 0, 1, 1, "상호"), new HwpTool.Cell(0, 1, 1, 1, "아코스쿨")))).isFalse();
        assertThat(AiDraftService.fillable(table(new HwpTool.Cell(0, 0, 1, 1, ""), new HwpTool.Cell(0, 1, 1, 1, " ")))).isFalse();
    }

    @Test
    void 표를_행렬_번호와_함께_한_줄씩() {
        String s = AiDraftService.render(table(
                new HwpTool.Cell(2, 1, 1, 1, "상호 또는 법인명칭"), new HwpTool.Cell(2, 2, 1, 1, ""),
                new HwpTool.Cell(3, 1, 1, 1, "대표자\n성명"), new HwpTool.Cell(3, 2, 1, 1, "")));
        assertThat(s).isEqualTo("r2: c1 '상호 또는 법인명칭' | c2 ''\nr3: c1 '대표자 성명' | c2 ''");
    }

    @Test
    void 파일_이름에서_확장자와_못_쓰는_글자를_뺀다() {
        assertThat(AiDraftService.base("[서식] 입찰참가신청서.hwp")).isEqualTo("[서식]_입찰참가신청서");
        assertThat(AiDraftService.base("a/b:c?.hwpx")).isEqualTo("a_b_c_");
    }
}
