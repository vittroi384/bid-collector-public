package kr.aicoschool.bid.calendar;

import kr.aicoschool.bid.deal.DealStatus;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class IcsTest {

    @Test
    void 쉼표_세미콜론_줄바꿈은_바꾸고_긴_줄은_75바이트로_접는다() {
        String title = "가상시 초등 AI 코딩 캠프 운영 용역; 강사 파견, 교구 포함 — 아주 긴 제목이 계속 이어지는 경우를 시험해요";
        var e = new CalendarService.Event(CalendarService.Type.DEADLINE, "공고 마감", Instant.parse("2027-01-20T01:00:00Z"),
                LocalDate.of(2027, 1, 20), false, 7, title, "가상시청\n교육과", null, DealStatus.REVIEW, "검토중", "김영업", true);
        String ics = Ics.write(List.of(e), Instant.parse("2026-12-14T00:00:00Z"));

        assertThat(ics).contains("DTSTART:20270120T010000Z\r\n").contains("DTEND:20270120T013000Z\r\n")
                .contains("UID:bid-7-deadline@aicoschool-bid");
        for (String line : ics.split("\r\n")) {
            assertThat(line.getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(75);
        }
        // 접은 줄을 다시 펴면 원래 글
        String unfolded = ics.replace("\r\n ", "");
        assertThat(unfolded).contains("SUMMARY:[공고 마감] 가상시 초등 AI 코딩 캠프 운영 용역\\; 강사 파견\\, 교구 포함")
                .contains("DESCRIPTION:가상시청\\n교육과\\n영업 단계: 검토중");
    }

    @Test
    void 우리_마감은_하루_종일() {
        var e = new CalendarService.Event(CalendarService.Type.DUE, "우리 마감", null, LocalDate.of(2027, 1, 15), true, 3,
                "AI 교육", null, null, DealStatus.INTEREST, "관심", null, true);
        String ics = Ics.write(List.of(e), Instant.parse("2026-12-14T00:00:00Z"));
        assertThat(ics).contains("DTSTART;VALUE=DATE:20270115\r\n").contains("DTEND;VALUE=DATE:20270116\r\n");
    }
}
