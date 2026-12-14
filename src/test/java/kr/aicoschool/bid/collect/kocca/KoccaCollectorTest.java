package kr.aicoschool.bid.collect.kocca;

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

class KoccaCollectorTest {

    private final KoccaCollector collector = new KoccaCollector(RestClient.create(), JsonMapper.builder().build(),
            new BidProperties(ZoneId.of("Asia/Seoul"), new BidProperties.Collect("", 7, 60),
                    new BidProperties.Keys("", "", "kc+key/1==")));

    // 명세 기준 예시, 실제 응답 아님 (docs/sources.md 6번: 명세표 이름과 샘플 이름을 한 건씩 섞음)
    private static final String OK = """
            {"INFO":{"resultCode":"INFO-000","resultMgs":"정상","title":"지원사업","pageNo":1,"numOfRows":100,"listCount":2,
             "list":[
               {"intcNoSeq":"3-22-J261-006","title":"2027 콘텐츠 창의인재 교육 운영기관 모집","regDt":"20261210",
                "cate":"모집공고","startDt":"20261210","endDt":"20261231","link":"www.kocca.kr/kocca/pims/view.do?intcNo=3-22-J261-006","hit":"10"},
               {"intcNoSeq":"3-22-J261-007","title":"영상 제작 지원","regDate":"1646924400000","cata":"지정공모",
                "viewStartDt":"1646924400000","viewEndDt":"1647010800000","link":"/kocca/pims/view.do?intcNo=3-22-J261-007"}]}}
            """;

    @Test
    void 키를_인코딩한다() {
        assertThat(collector.uri(1).toString()).contains("serviceKey=kc%2Bkey%2F1%3D%3D").contains("numOfRows=100");
    }

    @Test
    void 샘플_필드_이름과_YYYYMMDD() {
        NoticeDraft d = collector.toDraft(collector.parse(OK).getFirst());
        assertThat(d.sourceKey()).isEqualTo("3-22-J261-006");
        assertThat(d.kind()).isEqualTo("모집공고");
        assertThat(d.postedAt()).isEqualTo(Instant.parse("2026-12-09T15:00:00Z"));
        assertThat(d.deadlineAt()).isEqualTo(Instant.parse("2026-12-31T14:59:59Z"));
        assertThat(d.detailUrl()).isEqualTo("https://www.kocca.kr/kocca/pims/view.do?intcNo=3-22-J261-006");
    }

    @Test
    void 명세표_필드_이름과_epoch_밀리초() {
        NoticeDraft d = collector.toDraft(collector.parse(OK).get(1));
        assertThat(d.kind()).isEqualTo("지정공모");
        assertThat(d.postedAt()).isEqualTo(Instant.ofEpochMilli(1646924400000L));
        assertThat(d.deadlineAt()).isEqualTo(Instant.ofEpochMilli(1647010800000L));
        assertThat(d.detailUrl()).isEqualTo("https://www.kocca.kr/kocca/pims/view.do?intcNo=3-22-J261-007");
    }

    @Test
    void 결과_없음은_빈_목록() {
        assertThat(collector.parse("{\"INFO\":{\"resultCode\":\"INFO-200\",\"resultMsg\":\"검색 결과 없음\"}}")).isEmpty();
    }

    @Test
    void 잘못된_키는_재시도하지_않는다() {
        // 실제 응답(2026-12-14, 유효하지 않은 키로 호출)
        String real = "{\"INFO\":{\"resultCode\":\"INFO-100\",\"resultMgs\":\"유효하지 않은 서비스키 \",\"title\":\"한국콘텐츠진흥원 게시판 Open API\",\"pageNo\":1,\"numOfRows\":2,\"listCount\":0}}";
        assertThatThrownBy(() -> collector.parse(real))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("INFO-100")
                .hasMessageContaining("유효하지 않은 서비스키")
                .matches(e -> !((ApiException) e).retryable());
    }

    @Test
    void 실제_응답_사본을_공고로_잘린_제목은_공모명으로() throws Exception {
        // 실제 응답(2026-12-14, 2건). content 는 앞 두 줄만 남긴 사본
        String body;
        try (var in = getClass().getResourceAsStream("/kocca/list-real.json")) {
            body = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
        var items = collector.parse(body);
        assertThat(items).hasSize(2);
        NoticeDraft d = collector.toDraft(items.getFirst());
        assertThat(d.sourceKey()).isEqualTo("3-26-D00034-009");
        assertThat(d.title()).isEqualTo("(가칭)대한민국 게임박물관 조성 사업 간접보조사업자(운영사업자) 모집공모");
        assertThat(d.kind()).isEqualTo("모집공고");
        assertThat(d.postedAt()).isEqualTo(Instant.parse("2026-10-27T15:00:00Z"));
        assertThat(d.deadlineAt()).isEqualTo(Instant.parse("2027-01-18T14:59:59Z"));
        assertThat(d.detailUrl()).isEqualTo("https://www.kocca.kr/kocca/pims/view.do?intcNo=326D00034009&menuNo=204104");

        // 본문에 (공모명)이 없으면 잘린 제목 그대로
        assertThat(collector.toDraft(items.get(1)).title()).isEqualTo("[수정/상시공고] 2026년 글로벌게임허브센터 신규 입주기업 추가모집(...");
    }

    @Test
    void 제목이_잘리지_않았으면_본문을_보지_않는다() {
        var json = JsonMapper.builder().build();
        assertThat(KoccaCollector.title(json.readTree("{\"title\":\"짧은 제목\",\"content\":\"ㅇ (공모명) 다른 이름\"}")))
                .isEqualTo("짧은 제목");
        // (공모명)이 넷째 줄 이후면 쓰지 않음
        assertThat(KoccaCollector.title(json.readTree("{\"title\":\"긴 제...\",\"content\":\"a\\r\\nb\\r\\nc\\r\\nㅇ (공모명) 늦은 이름\"}")))
                .isEqualTo("긴 제...");
    }
}
