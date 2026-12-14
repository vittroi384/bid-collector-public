package kr.aicoschool.bid.collect;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

class ParseTest {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void 날짜_모양이_달라도_읽는다() {
        Instant expected = Instant.parse("2025-07-01T06:23:47Z").minusSeconds(9 * 3600);
        assertThat(Parse.instant("2025-07-01 06:23:47", SEOUL)).isEqualTo(expected);
        assertThat(Parse.instant("20250701062347", SEOUL)).isEqualTo(expected);
        assertThat(Parse.instant("2025.07.01", SEOUL)).isEqualTo(Instant.parse("2025-06-30T15:00:00Z"));
        assertThat(Parse.instant("", SEOUL)).isNull();
    }

    @Test
    void 날짜만_있는_마감은_그날_끝으로() {
        assertThat(Parse.deadline("20251231", SEOUL)).isEqualTo(Instant.parse("2025-12-31T14:59:59Z"));
    }

    @Test
    void 기간_문자열은_마지막_날짜가_마감() {
        assertThat(Parse.lastDateAsDeadline("2025-01-02 ~ 2025-01-31", SEOUL))
                .isEqualTo(Instant.parse("2025-01-31T14:59:59Z"));
        assertThat(Parse.lastDateAsDeadline("예산 소진 시까지", SEOUL)).isNull();
    }

    @Test
    void 금액() {
        assertThat(Parse.amount("123,000,000")).isEqualTo(123_000_000L);
        assertThat(Parse.amount("1.23E8")).isEqualTo(123_000_000L);
        assertThat(Parse.amount("0")).isNull();
        assertThat(Parse.amount("미정")).isNull();
    }

    @Test
    void items_세_가지_모양() {
        assertThat(Parse.items(json.readTree("[{\"a\":1},{\"a\":2}]"))).hasSize(2);
        assertThat(Parse.items(json.readTree("{\"item\":[{\"a\":1},{\"a\":2}]}"))).hasSize(2);
        assertThat(Parse.items(json.readTree("{\"item\":{\"a\":1}}"))).hasSize(1);
        assertThat(Parse.items(json.readTree("\"\""))).isEmpty();
    }

    @Test
    void 주소_고치기() {
        assertThat(Parse.url("/web/view.do?id=1", "https://www.bizinfo.go.kr")).isEqualTo("https://www.bizinfo.go.kr/web/view.do?id=1");
        assertThat(Parse.url("www.kocca.kr/x", "o")).isEqualTo("https://www.kocca.kr/x");
        assertThat(Parse.url("https://a.b/c", "o")).isEqualTo("https://a.b/c");
    }
}
