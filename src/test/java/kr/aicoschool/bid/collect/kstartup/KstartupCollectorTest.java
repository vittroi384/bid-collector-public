package kr.aicoschool.bid.collect.kstartup;

import kr.aicoschool.bid.collect.ApiException;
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

class KstartupCollectorTest {

    private final KstartupCollector collector = new KstartupCollector(RestClient.create(), JsonMapper.builder().build(),
            new BidProperties(ZoneId.of("Asia/Seoul"), new BidProperties.Collect("", 7, 60),
                    new BidProperties.Keys("ab+cd/ef==", "", "")));

    // 명세 기준 예시, 실제 응답 아님 (docs/sources.md 5번, 설계서 v3.0 예시값 모양)
    private static final String OK = """
            {"currentCount":2,"matchCount":2,"page":1,"perPage":100,"totalCount":2,
             "data":{"item":[
               {"pbanc_sn":"14212","biz_pbanc_nm":"2026 강원 AI 스타트업 육성 프로그램 참가기업 모집","pbanc_ntrp_nm":"강원창조경제혁신센터",
                "sprv_inst":"공공기관","supt_biz_clsfc":"창업교육","supt_regin":"강원","pbanc_rcpt_bgng_dt":"20261201",
                "pbanc_rcpt_end_dt":"20261222","detl_pg_url":"www.k-startup.go.kr/web/contents/bizpbanc-ongoing.do?schM=view&pbancSn=14212",
                "biz_aply_url":"https://apply.example","rcrt_prgs_yn":"Y"},
               {"pbanc_sn":"14213","biz_pbanc_nm":"","intg_pbanc_biz_nm":"통합공고 사업","pbanc_rcpt_end_dt":"2026-12-31 00:00:00"}]}}
            """;

    @Test
    void 키와_조건을_인코딩한다() {
        String uri = collector.uri(2).toString();
        assertThat(uri).contains("serviceKey=ab%2Bcd%2Fef%3D%3D").contains("page=2").contains("returnType=json");
        assertThat(uri).contains("cond%5Brcrt_prgs_yn").contains("EQ%5D=Y");
    }

    @Test
    void 정상_응답을_공고로() {
        var items = Parse.items(collector.parseResponse(OK).path("data"));
        assertThat(items).hasSize(2);
        NoticeDraft d = collector.toDraft(items.getFirst());
        assertThat(d.sourceKey()).isEqualTo("14212");
        assertThat(d.title()).isEqualTo("2026 강원 AI 스타트업 육성 프로그램 참가기업 모집");
        assertThat(d.organization()).isEqualTo("강원창조경제혁신센터");
        assertThat(d.region()).isEqualTo("강원");
        assertThat(d.postedAt()).isEqualTo(java.time.Instant.parse("2026-11-30T15:00:00Z")); // 게시일 필드가 없어 접수 시작일(20261201) 0시
        assertThat(d.deadlineAt()).isEqualTo(Instant.parse("2026-12-22T14:59:59Z"));
        assertThat(d.detailUrl()).isEqualTo("https://www.k-startup.go.kr/web/contents/bizpbanc-ongoing.do?schM=view&pbancSn=14212");

        NoticeDraft second = collector.toDraft(items.get(1));
        assertThat(second.title()).isEqualTo("통합공고 사업");
        assertThat(second.deadlineAt()).isEqualTo(Instant.parse("2026-12-30T15:00:00Z")); // 시각이 있으면 그대로
    }

    @Test
    void 키_오류는_재시도하지_않는다() {
        String xml = "<OpenAPI_ServiceResponse><cmmMsgHeader><errMsg>SERVICE ERROR</errMsg>"
                + "<returnAuthMsg>SERVICE_KEY_IS_NOT_REGISTERED_ERROR</returnAuthMsg><returnReasonCode>30</returnReasonCode>"
                + "</cmmMsgHeader></OpenAPI_ServiceResponse>";
        assertThatThrownBy(() -> collector.parseResponse(xml))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("30")
                .matches(e -> !((ApiException) e).retryable());
    }

    @Test
    void data_가_없는_JSON_은_오류() {
        assertThatThrownBy(() -> collector.parseResponse("{\"code\":-4,\"msg\":\"등록되지 않은 인증키 입니다.\"}"))
                .isInstanceOf(ApiException.class)
                .matches(e -> !((ApiException) e).retryable());
    }

    private String real(String path) throws java.io.IOException {
        try (var in = getClass().getResourceAsStream(path)) {
            return new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    @Test
    void 실제_응답_사본을_공고로() throws Exception {
        // 실제 응답(2026-12-14, perPage=1): data 가 평평한 배열, 빈 값은 null, pbanc_sn 은 숫자. 문의 전화는 지운 사본
        var items = Parse.items(collector.parseResponse(real("/kstartup/list-real.json")).path("data"));
        assertThat(items).hasSize(1);
        NoticeDraft d = collector.toDraft(items.getFirst());
        assertThat(d.sourceKey()).isEqualTo("179986");
        assertThat(d.title()).isEqualTo("2026년 스타트업 전문 분야 컨설팅 WEEK 참여자 모집");
        assertThat(d.organization()).isEqualTo("광진경제허브센터");
        assertThat(d.region()).isEqualTo("전국");
        assertThat(d.deadlineAt()).isEqualTo(Instant.parse("2026-12-16T14:59:59Z"));
        assertThat(d.detailUrl()).isEqualTo("https://www.k-startup.go.kr/web/contents/bizpbanc-ongoing.do?schM=view&pbancSn=179986");
    }
}
