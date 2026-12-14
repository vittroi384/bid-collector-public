package kr.aicoschool.bid.web;

import kr.aicoschool.bid.deal.DealStatus;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static kr.aicoschool.bid.deal.DealStatus.*;
import static org.assertj.core.api.Assertions.assertThat;

class StatsMathTest {

    @Test
    void 수주율() {
        assertThat(StatsMath.winRate(3, 1)).isEqualTo(0.75);
        assertThat(StatsMath.winRate(0, 4)).isEqualTo(0.0);
        assertThat(StatsMath.winRate(0, 0)).isNull();   // 0% 와 "아직 결과 없음"을 구분
    }

    @Test
    void 단계별_머문_날은_끝난_구간만_평균() {
        Instant t = Instant.parse("2026-11-01T00:00:00Z");
        List<StatsMath.Change> c = List.of(
                // 딜 1: 관심 2일 → 검토 4일 → 제출 → 수주
                new StatsMath.Change(1, INTEREST, t),
                new StatsMath.Change(1, REVIEW, t.plus(Duration.ofDays(2))),
                new StatsMath.Change(1, SUBMITTED, t.plus(Duration.ofDays(6))),
                new StatsMath.Change(1, WON, t.plus(Duration.ofDays(16))),
                // 딜 2: 관심 4일 → 검토(아직 머무는 중, 세지 않음)
                new StatsMath.Change(2, INTEREST, t),
                new StatsMath.Change(2, REVIEW, t.plus(Duration.ofDays(4))));
        var avg = StatsMath.avgDaysInStage(c);
        assertThat(avg.get(INTEREST)).isEqualTo(3.0);
        assertThat(avg.get(REVIEW)).isEqualTo(4.0);
        assertThat(avg.get(SUBMITTED)).isEqualTo(10.0);
        assertThat(avg).doesNotContainKey(WON);
    }

    @Test
    void 딜이_바뀌는_경계는_잇지_않는다() {
        Instant t = Instant.parse("2026-11-01T00:00:00Z");
        var avg = StatsMath.avgDaysInStage(List.of(
                new StatsMath.Change(1, INTEREST, t),
                new StatsMath.Change(2, INTEREST, t.plus(Duration.ofDays(9)))));
        assertThat(avg).isEmpty();
    }

    @Test
    void 결과는_제출한_뒤에만() {
        assertThat(DealStatus.whyNot(INTEREST, WON)).isNotNull();
        assertThat(DealStatus.whyNot(REVIEW, LOST)).isNotNull();
        assertThat(DealStatus.whyNot(SUBMITTED, WON)).isNull();
        assertThat(DealStatus.whyNot(WON, LOST)).isNull();
        assertThat(DealStatus.whyNot(INTEREST, DROPPED)).isNull();
        assertThat(DealStatus.whyNot(REVIEW, REVIEW)).isNotNull();
    }
}
