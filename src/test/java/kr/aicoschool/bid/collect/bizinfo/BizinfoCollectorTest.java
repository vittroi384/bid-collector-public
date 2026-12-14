package kr.aicoschool.bid.collect.bizinfo;

import kr.aicoschool.bid.collect.ApiException;
import kr.aicoschool.bid.collect.Parse;
import kr.aicoschool.bid.config.BidProperties;
import kr.aicoschool.bid.notice.NoticeDraft;
import kr.aicoschool.bid.notice.Tags;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BizinfoCollectorTest {

    private final JsonMapper json = JsonMapper.builder().build();
    private final BizinfoCollector collector = new BizinfoCollector(RestClient.create(), json,
            new BidProperties(ZoneId.of("Asia/Seoul"), new BidProperties.Collect("", 7, 60),
                    new BidProperties.Keys("ab+cd/ef==", "", "")));

    private List<JsonNode> realItems() throws IOException {
        // 실제 응답(2026-12-14, 2건). 문의처(refrncNm)는 지운 사본
        try (var in = getClass().getResourceAsStream("/bizinfo/list-real.json")) {
            String body = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            return Parse.items(collector.parseResponse(body).path("body").path("items"));
        }
    }

    @Test
    void data_go_kr_키를_인코딩한다() {
        String uri = collector.uri(2).toString();
        assertThat(uri).startsWith("https://apis.data.go.kr/1421000/bizinfo/pblancBsnsService?")
                .contains("serviceKey=ab%2Bcd%2Fef%3D%3D").contains("dataType=json").contains("pageNo=2");
    }

    @Test
    void 실제_응답을_공고로() throws IOException {
        List<JsonNode> items = realItems();
        assertThat(items).hasSize(2);
        NoticeDraft d = collector.toDraft(items.getFirst());
        assertThat(d.sourceKey()).isEqualTo("PBLN_000000000128359");
        assertThat(d.title()).isEqualTo("2027년 제조기반기업 공정자동화 구축 지원사업 공고");
        assertThat(d.organization()).isEqualTo("중소벤처기업부");
        assertThat(d.demandOrg()).isEqualTo("한국생산기술연구원");
        assertThat(d.kind()).isEqualTo("기술");
        assertThat(d.postedAt()).isEqualTo(Instant.parse("2026-12-11T04:30:59Z"));
        assertThat(d.deadlineAt()).isEqualTo(Instant.parse("2027-01-21T14:59:59Z"));
        assertThat(d.detailUrl()).isEqualTo("https://www.bizinfo.go.kr/sii/siia/selectSIIA200Detail.do?pblancId=PBLN_000000000128359");
    }

    @Test
    void 전국_공고는_해시태그에_강원이_있어도_강원_아님() throws IOException {
        // 실제 응답: 시·도 이름이 전부 붙어 있음
        for (JsonNode item : realItems()) {
            assertThat(item.path("hashtags").asString()).contains("강원");
            assertThat(collector.toDraft(item).tags()).isEmpty();
        }
    }

    @Test
    void 강원만_붙은_공고나_제목_머리말이_강원이면_강원() {
        // 명세 기준 예시, 실제 응답 아님 (실제 필드 이름에 강원 공고 값을 넣어 만든 것)
        assertThat(BizinfoCollector.gangwon(json.readTree("{\"pblancNm\":\"청년 창업 지원\",\"hashtags\":\"창업,강원,2026,춘천시\"}"))).isTrue();
        assertThat(BizinfoCollector.gangwon(json.readTree("{\"pblancNm\":\"권역 지원\",\"hashtags\":\"기술,강원,충북,충남,2026\"}"))).isTrue();
        assertThat(BizinfoCollector.gangwon(json.readTree("{\"pblancNm\":\"[강원] 원주시 소상공인 지원\",\"hashtags\":\"\"}"))).isTrue();
        assertThat(BizinfoCollector.gangwon(json.readTree("{\"pblancNm\":\"서울 지원\",\"hashtags\":\"서울,2026\"}"))).isFalse();
        // 9개 이상 시·도 → 전국으로 봄
        assertThat(BizinfoCollector.gangwon(json.readTree(
                "{\"pblancNm\":\"x\",\"hashtags\":\"서울,부산,대구,인천,대전,울산,세종,경기,강원\"}"))).isFalse();
        assertThat(collector.toDraft(json.readTree("{\"pblancId\":\"P1\",\"pblancNm\":\"[강원] 춘천시 지원\"}")).tags())
                .containsExactly(Tags.GANGWON);
    }

    @Test
    void 게이트웨이_키_오류는_재시도하지_않는다() {
        String err = "{\"OpenAPI_ServiceResponse\":{\"cmmMsgHeader\":{\"errMsg\":\"SERVICE_KEY_IS_NOT_REGISTERED_ERROR\","
                + "\"returnAuthMsg\":\"등록되지 않은 서비스키\",\"returnReasonCode\":\"30\"}}}";
        assertThatThrownBy(() -> collector.parseResponse(err))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("30")
                .matches(e -> !((ApiException) e).retryable());
    }
}
