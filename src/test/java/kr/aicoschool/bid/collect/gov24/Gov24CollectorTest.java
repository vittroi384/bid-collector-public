package kr.aicoschool.bid.collect.gov24;

import kr.aicoschool.bid.collect.ApiException;
import kr.aicoschool.bid.collect.CollectWindow;
import kr.aicoschool.bid.collect.Parse;
import kr.aicoschool.bid.config.BidProperties;
import kr.aicoschool.bid.notice.NoticeDraft;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class Gov24CollectorTest {

    private final Gov24Collector collector = new Gov24Collector(RestClient.create(), JsonMapper.builder().build(),
            new BidProperties(ZoneId.of("Asia/Seoul"), new BidProperties.Collect("", 7, 60),
                    new BidProperties.Keys("ab+cd/ef==", "", "")));

    // 명세 기준 예시, 실제 응답 아님 (docs/sources.md 3번의 필드 이름)
    private static final String OK = """
            {"page":1,"perPage":100,"totalCount":5000,"currentCount":1,"matchCount":1,
             "data":[{"서비스ID":"000000465790","서비스명":"청년 디지털 역량 교육 지원","소관기관명":"강원특별자치도",
               "소관기관코드":"6420000","접수기관":"주민센터","서비스분야":"고용·창업","지원유형":"현금",
               "등록일시":"20261201093000","수정일시":"20261214080000","신청기한":"2026.12.01 ~ 2026.12.31",
               "상세조회URL":"https://www.gov.kr/portal/rcvfvrSvc/dtlEx/000000465790"}]}
            """;

    @Test
    void 키와_한글_조건을_인코딩한다() {
        var w = new CollectWindow(Instant.parse("2026-12-14T00:00:00Z"), Instant.parse("2026-12-14T06:00:00Z"));
        String uri = collector.uri(w, 1).toString();
        assertThat(uri).contains("serviceKey=ab%2Bcd%2Fef%3D%3D");
        assertThat(uri).contains("cond%5B%EC%88%98%EC%A0%95%EC%9D%BC%EC%8B%9C").contains("GTE%5D=20261214090000");
    }

    @Test
    void 정상_응답을_공고로() {
        var items = Parse.items(collector.parseResponse(OK).path("data"));
        NoticeDraft d = collector.toDraft(items.getFirst());
        assertThat(d.sourceKey()).isEqualTo("000000465790");
        assertThat(d.title()).isEqualTo("청년 디지털 역량 교육 지원");
        assertThat(d.organization()).isEqualTo("강원특별자치도");
        assertThat(d.kind()).isEqualTo("고용·창업");
        assertThat(d.postedAt()).isEqualTo(Instant.parse("2026-12-01T00:30:00Z"));
        assertThat(d.deadlineAt()).isEqualTo(Instant.parse("2026-12-31T14:59:59Z"));
        assertThat(d.detailUrl()).endsWith("/000000465790");
    }

    @Test
    void 키_오류는_재시도하지_않는다() {
        assertThatThrownBy(() -> collector.parseResponse("{\"code\":-4,\"msg\":\"등록되지 않은 인증키 입니다.\"}"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("-4")
                .matches(e -> !((ApiException) e).retryable());
    }

    private String real(String path) throws java.io.IOException {
        try (var in = getClass().getResourceAsStream(path)) {
            return new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    @Test
    void 실제_응답_사본을_공고로() throws Exception {
        // 실제 응답(2026-12-14, perPage=1). 전화문의 필드는 지운 사본
        var items = Parse.items(collector.parseResponse(real("/gov24/list-real.json")).path("data"));
        assertThat(items).hasSize(1);
        NoticeDraft d = collector.toDraft(items.getFirst());
        assertThat(d.sourceKey()).isEqualTo("105100000001");
        assertThat(d.title()).isEqualTo("근로·자녀장려금");
        assertThat(d.organization()).isEqualTo("국세청");
        assertThat(d.postedAt()).isEqualTo(Instant.parse("2020-12-17T05:26:13Z")); // yyyyMMddHHmmss
        assertThat(d.detailUrl()).startsWith("https://plus.gov.kr/portal/benefitV2/");
    }

    @Test
    void 회사가_받을_수_있는_것만_남긴다() {
        // 사용자구분 실제 값(12-14, 500건 표본)
        var m = tools.jackson.databind.json.JsonMapper.builder().build();
        org.assertj.core.api.Assertions.assertThat(Gov24Collector.forBusiness(m.readTree("{\"사용자구분\":\"개인\"}"))).isFalse();
        org.assertj.core.api.Assertions.assertThat(Gov24Collector.forBusiness(m.readTree("{\"사용자구분\":\"개인||가구\"}"))).isFalse();
        org.assertj.core.api.Assertions.assertThat(Gov24Collector.forBusiness(m.readTree("{}"))).isFalse();
        org.assertj.core.api.Assertions.assertThat(Gov24Collector.forBusiness(m.readTree("{\"사용자구분\":\"법인/시설/단체\"}"))).isTrue();
        org.assertj.core.api.Assertions.assertThat(Gov24Collector.forBusiness(m.readTree("{\"사용자구분\":\"개인||소상공인||법인/시설/단체\"}"))).isTrue();
    }
}
