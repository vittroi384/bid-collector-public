package kr.aicoschool.bid.ai;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * 진짜 python-hwpx 로 새 문서 만들기 → 읽기 → 표 칸 채우기. 파이썬·python-hwpx 가 없으면 건너뛴다.
 * 파이썬 위치는 BID_HWP_PYTHON(없으면 python3).
 */
class HwpToolLiveTest {

    @Test
    void 만들고_읽고_채운다() {
        String py = System.getenv("BID_HWP_PYTHON");
        HwpTool hwp = new HwpTool(py == null ? "python3" : py);
        assumeTrue(hwp.available(), "python-hwpx 없음 → 건너뜀");

        byte[] made = hwp.create(new HwpTool.Draft("시험 제안서",
                List.of(new HwpTool.Section("1. 사업 이해", List.of("첫 문단", "[확인 필요] 둘째")))));
        assertThat(made).isNotNull();
        HwpTool.Doc doc = hwp.read(made, "hwpx");
        assertThat(doc.text()).contains("시험 제안서").contains("[확인 필요] 둘째");
        assertThat(doc.tables()).isEmpty();

        // 표가 없는 문서에 칸 채우기 → 실패한 칸만 건너뛰고 문서는 나온다
        HwpTool.FillResult[] rep = new HwpTool.FillResult[1];
        byte[] filled = hwp.fill(made, "hwpx", List.of(new HwpTool.Fill(0, 0, 0, "x")), rep);
        assertThat(filled).isNotNull();
        assertThat(rep[0].filled()).isZero();
        assertThat(rep[0].skipped()).hasSize(1);
    }
}
