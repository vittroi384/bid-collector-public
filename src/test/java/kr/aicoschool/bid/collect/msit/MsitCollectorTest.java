package kr.aicoschool.bid.collect.msit;

import kr.aicoschool.bid.collect.ApiException;
import kr.aicoschool.bid.config.BidProperties;
import kr.aicoschool.bid.notice.NoticeDraft;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MsitCollectorTest {

    private final MsitCollector collector = new MsitCollector(RestClient.create(), JsonMapper.builder().build(),
            new BidProperties(ZoneId.of("Asia/Seoul"), new BidProperties.Collect("", 7, 60),
                    new BidProperties.Keys("ab+cd/ef==", "", "")), null);

    // 명세 기준 예시, 실제 응답 아님 (docs/sources-extra.md E 의 필드 이름. 감싸는 모양은 [미확인]이라 두 가지)
    private static final String PLAIN = """
            {"response":{"header":{"resultCode":"00","resultMsg":"NORMAL SERVICE."},
             "body":{"pageNo":1,"numOfRows":50,"totalCount":1,"items":{"item":[
               {"subject":"2027년 SW중심대학 지원사업 공고","viewUrl":"https://www.msit.go.kr/bbs/view.do?nttSeqNo=3001",
                "deptName":"소프트웨어정책과","managerName":"담당","pressDt":"2026-12-12"}]}}}}
            """;
    private static final String WRAPPED = """
            {"response":[{"header":{"resultCode":"00","resultMsg":"NORMAL SERVICE."}},
             {"body":{"items":[{"item":{"subject":"디지털 교육 사업 공고","viewUrl":"/bbs/view.do?nttSeqNo=3002","pressDt":"2026-12-13"}}]}}]}
            """;

    @Test
    void 키_파라미터는_대문자_ServiceKey_로_인코딩() {
        assertThat(collector.uri(1).toString()).contains("ServiceKey=ab%2Bcd%2Fef%3D%3D").contains("returnType=json");
    }

    @Test
    void 정상_응답을_공고로() {
        var items = MsitCollector.items(collector.parseResponse(PLAIN));
        NoticeDraft d = collector.toDraft(items.getFirst());
        assertThat(d.sourceKey()).isEqualTo("https://www.msit.go.kr/bbs/view.do?nttSeqNo=3001");
        assertThat(d.title()).isEqualTo("2027년 SW중심대학 지원사업 공고");
        assertThat(d.demandOrg()).isEqualTo("소프트웨어정책과");
        assertThat(d.postedAt()).isEqualTo(Instant.parse("2026-12-11T15:00:00Z"));
        assertThat(d.deadlineAt()).isNull();
    }

    @Test
    void 한_번_더_감싼_모양도_받는다() {
        var items = MsitCollector.items(collector.parseResponse(WRAPPED));
        assertThat(items).hasSize(1);
        assertThat(collector.toDraft(items.getFirst()).detailUrl()).isEqualTo("https://www.msit.go.kr/bbs/view.do?nttSeqNo=3002");
    }

    @Test
    void 긴_주소는_해시로_키를_줄인다() {
        String longUrl = "https://www.msit.go.kr/" + "a".repeat(200);
        assertThat(MsitCollector.key(longUrl)).hasSize(40);
        assertThat(MsitCollector.key(longUrl)).isEqualTo(MsitCollector.key(longUrl));
    }

    @Test
    void 키_오류는_재시도하지_않는다() {
        String xml = "<OpenAPI_ServiceResponse><cmmMsgHeader><errMsg>SERVICE ERROR</errMsg>"
                + "<returnAuthMsg>SERVICE_KEY_IS_NOT_REGISTERED_ERROR</returnAuthMsg><returnReasonCode>30</returnReasonCode>"
                + "</cmmMsgHeader></OpenAPI_ServiceResponse>";
        assertThatThrownBy(() -> collector.parseResponse(xml))
                .isInstanceOf(ApiException.class)
                .matches(e -> !((ApiException) e).retryable());
    }

    @Test
    void 실제_응답_사본을_공고로() throws Exception {
        // 실제 응답(2026-12-14) 앞 2건. 담당자 이름·전화는 지운 사본
        String body;
        try (var in = getClass().getResourceAsStream("/msit/list-real.json")) {
            body = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
        var items = MsitCollector.items(collector.parseResponse(body));
        assertThat(items).hasSize(2);
        NoticeDraft d = collector.toDraft(items.getFirst());
        assertThat(d.sourceKey()).isEqualTo("https://www.msit.go.kr/bbs/view.do?sCode=user&mId=311&mPid=121&bbsSeqNo=100&nttSeqNo=3186922");
        assertThat(d.title()).isEqualTo("「AI Co-Scientist Challenge Korea 2027」 대회 공고");
        assertThat(d.demandOrg()).isEqualTo("과학기술인공지능혁신과");
        assertThat(d.postedAt()).isEqualTo(Instant.parse("2026-12-10T15:00:00Z"));
    }

    // ── 상세 쪽(실제 쪽 사본: detail-*.html, 첨부 공고문: attach-*.md) ──

    private static byte[] resource(String path) throws java.io.IOException {
        try (var in = MsitCollectorTest.class.getResourceAsStream(path)) {
            return in.readAllBytes();
        }
    }

    @Test
    void 상세_쪽의_첫_md_첨부_주소() throws java.io.IOException {
        String url = "https://www.msit.go.kr/bbs/view.do?sCode=user&mId=311&mPid=121&bbsSeqNo=100&nttSeqNo=3186919";
        var page = MsitCollector.parseHtml(resource("/msit/detail-3186919.html"), url);
        assertThat(MsitCollector.mdUrl(page)).isEqualTo("https://www.msit.go.kr/ssm/file/fileDown.do?atchFileNo=55808&fileOrd=4");
    }

    @Test
    void md_첨부가_없으면_null() throws java.io.IOException {
        String url = "https://www.msit.go.kr/bbs/view.do?nttSeqNo=3186916";
        assertThat(MsitCollector.mdUrl(MsitCollector.parseHtml(resource("/msit/detail-3186916.html"), url))).isNull();
    }
}
