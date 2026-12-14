package kr.aicoschool.bid.ops;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CollectHealthTest {

    @Test
    void 실패_메시지에서_오류_코드_읽기() {
        assertThat(CollectHealth.code("나라장터 오류 07: 입력범위값 초과")).isEqualTo("07");
        assertThat(CollectHealth.code("K-Startup 오류 -401: 키 오류")).isEqualTo("-401");
        assertThat(CollectHealth.code("나라장터 HTTP 500: <html>")).isEqualTo("500");
        assertThat(CollectHealth.code("나라장터 사전규격: 나라장터 오류 22: 한도")).isEqualTo("22");
        assertThat(CollectHealth.code("나라장터 오류 :")).isEqualTo("없음");
        assertThat(CollectHealth.code("강원테크노파크 공지: 목록 표가 없음")).isEqualTo("기타");
        assertThat(CollectHealth.code(null)).isEqualTo("기타");
    }
}
