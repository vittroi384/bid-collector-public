package kr.aicoschool.bid.collect.detail;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * 진짜 Tesseract 로 실제 강원TP 본문 그림(문의처를 잘라 낸 사본)을 읽어 본다.
 * Tesseract 가 없으면 건너뛴다(평소 테스트는 Tesseract 없이 통과). 명령·언어 자료 위치는 BID_OCR_COMMAND·BID_OCR_TESSDATA.
 */
class OcrLiveTest {

    @Test
    void 진짜_Tesseract_로_그림_속_마감일() throws IOException {
        String cmd = System.getenv("BID_OCR_COMMAND");
        Ocr ocr = new Ocr(cmd == null ? "tesseract" : cmd, System.getenv("BID_OCR_TESSDATA"));
        assumeTrue(ocr.available(), "Tesseract 없음 → 건너뜀");
        byte[] png;
        try (var in = getClass().getResourceAsStream("/gwtp/ocr-2897.png")) {
            png = in.readAllBytes();
        }
        String text = ocr.read(png);
        assertThat(text).contains("모집기간");
        assertThat(DeadlineText.extract(text, LocalDate.of(2026, 4, 8), ZoneId.of("Asia/Seoul")))
                .isEqualTo(Instant.parse("2026-04-28T14:59:59Z"));
    }
}
