package kr.aicoschool.bid.collect.gwedu;

import kr.aicoschool.bid.collect.ApiException;
import kr.aicoschool.bid.config.BidProperties;
import kr.aicoschool.bid.notice.NoticeDraft;
import kr.aicoschool.bid.notice.Source;
import kr.aicoschool.bid.notice.Tags;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import static kr.aicoschool.bid.collect.gwedu.GweduPagesTest.fixture;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** 원주 지원청 게시판 + 도교육청 목록만 켜고(나머지는 skip) 가짜 서버로 한 번 돈다. DB 에 저장된 글은 없다고 본다. */
class GweduCollectorTest {

    private static final BidProperties PROPS = new BidProperties(ZoneId.of("Asia/Seoul"), new BidProperties.Collect("", 7, 60),
            new BidProperties.Keys("", "", ""));
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-14T03:00:00Z"), ZoneId.of("Asia/Seoul"));
    private static final List<String> ALL_BUT_WONJU = GweduBoards.ALL.stream().map(GweduBoards.Board::name)
            .filter(n -> !n.equals("원주")).toList();

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).ignoreExpectOrder(true).build();

    private GweduCollector collector(List<String> skip) {
        return new GweduCollector(builder.build(), PROPS, new GweduProperties(skip), mock(NamedParameterJdbcTemplate.class), CLOCK,
                new GweduCollector.HostPacer(Duration.ZERO));
    }

    private static final GweduBoards.Board WONJU = GweduBoards.ALL.get(1);

    @Test
    void 기본_건너뛰기는_설정에서_오고_목록에는_남아_있다() {
        var c = collector(List.of("홍천", "정선", "양구"));
        assertThat(GweduBoards.ALL).hasSize(17);
        assertThat(c.boards()).hasSize(14).extracting(GweduBoards.Board::name).doesNotContain("홍천", "정선", "양구");
        assertThat(collector(List.of()).boards()).hasSize(17);
    }

    @Test
    void 원주_게시판과_도교육청을_받아_상세는_새_글만_정해진_수까지() throws IOException {
        server.expect(ExpectedCount.once(), requestTo(WONJU.rssUrl()))
                .andExpect(header("User-Agent", GweduCollector.USER_AGENT))
                .andRespond(withSuccess(fixture("wonju-rss.xml"), MediaType.APPLICATION_XML));
        server.expect(ExpectedCount.once(), requestTo(WONJU.listUrl()))
                .andRespond(withSuccess(fixture("wonju-list.html"), MediaType.TEXT_HTML));
        server.expect(ExpectedCount.once(), requestTo(GweduBoards.GWE_LIST))
                .andRespond(withSuccess(fixture("gwe-list.html"), MediaType.TEXT_HTML));
        // 상세: 어느 글이든 같은 사본을 돌려준다(번호·마감 읽기는 GweduPagesTest 에서 글마다 본다)
        server.expect(ExpectedCount.manyTimes(), requestTo(startsWith(WONJU.origin() + "/boardCnts/view.do")))
                .andRespond(withSuccess(fixture("wonju-view-7722088.html"), MediaType.TEXT_HTML));
        server.expect(ExpectedCount.manyTimes(), requestTo(startsWith(GweduBoards.GWE_ORIGIN + "/open/bbs/view.do")))
                .andRespond(withSuccess(fixture("gwe-view-58645.html"), MediaType.TEXT_HTML));

        List<NoticeDraft> drafts = collector(ALL_BUT_WONJU).fetch(null);
        server.verify();

        // 원주 20건(RSS) + 도교육청 10건
        assertThat(drafts).hasSize(30);
        assertThat(drafts).allSatisfy(d -> {
            assertThat(d.source()).isEqualTo(Source.GWEDU);
            assertThat(d.region()).isEqualTo("강원");
            assertThat(d.tags()).contains(Tags.GANGWON_EDU);
        });
        NoticeDraft jingwang = drafts.stream().filter(d -> d.sourceKey().equals("kwwje-7722088")).findFirst().orElseThrow();
        assertThat(jingwang.organization()).isEqualTo("강원특별자치도원주교육지원청");
        assertThat(jingwang.detailUrl()).isEqualTo(WONJU.viewUrl("7722088"));
        assertThat(jingwang.tags()).containsExactly(Tags.GANGWON_EDU, Tags.SMALL_CONTRACT);   // 제목에 "소액 수의"
        assertThat(jingwang.postedAt()).isEqualTo(Instant.parse("2026-12-10T15:00:00Z"));
        assertThat(jingwang.deadlineAt()).isEqualTo(Instant.parse("2026-12-17T01:00:00Z"));
        var raw = JsonMapper.builder().build().readTree(jingwang.raw());
        assertThat(raw.path("g2bNo").asString()).isEqualTo("R26BK01898979");
        assertThat(raw.path("detailRead").asBoolean()).isTrue();

        NoticeDraft gwe = drafts.stream().filter(d -> d.sourceKey().equals("gwe-58709")).findFirst().orElseThrow();
        assertThat(gwe.organization()).isEqualTo("강원특별자치도횡성교육지원청");   // 제목 앞 [횡성교육지원청]
        assertThat(gwe.detailUrl()).isEqualTo("https://www.gwe.go.kr/open/bbs/view.do?key=bTIzMDUzMTA3NjczNjY=&bbsSn=58709");

        // 상세는 한 번에 MAX_READS 건까지만
        long read = drafts.stream().filter(d -> d.raw().contains("\"detailRead\":true")).count();
        assertThat(read).isLessThanOrEqualTo(GweduCollector.MAX_READS).isPositive();
        // RSS 에만 있던 글(목록 날짜 없음)도 상세를 읽었으면 작성일이 채워진다
        assertThat(drafts.stream().filter(d -> d.raw().contains("\"detailRead\":true")))
                .allSatisfy(d -> assertThat(d.postedAt()).isNotNull());
    }

    @Test
    void 게시판_하나가_실패해도_나머지는_받고_전부_실패하면_출처_실패() throws IOException {
        server.expect(ExpectedCount.once(), requestTo(WONJU.rssUrl())).andRespond(withServerError());
        server.expect(ExpectedCount.once(), requestTo(WONJU.listUrl()))
                .andRespond(withSuccess(fixture("wonju-list.html"), MediaType.TEXT_HTML));
        server.expect(ExpectedCount.once(), requestTo(GweduBoards.GWE_LIST)).andRespond(withServerError());
        server.expect(ExpectedCount.manyTimes(), requestTo(startsWith(WONJU.origin() + "/boardCnts/view.do"))).andRespond(withServerError());

        List<NoticeDraft> drafts = collector(ALL_BUT_WONJU).fetch(null);
        // RSS·도교육청은 실패, 목록 10건은 받는다. 상세가 실패한 글은 마감 없이 두고 다음에 다시 읽는다
        assertThat(drafts).hasSize(10);
        assertThat(drafts).allSatisfy(d -> assertThat(d.raw()).doesNotContain("detailRead"));
        // 실패한 요청을 그 자리에서 다시 부르지 않는다(호스트당 목록 2번 안)
        server.verify();

        server.reset();
        server.expect(ExpectedCount.manyTimes(), requestTo(startsWith("https://"))).andRespond(withServerError());
        assertThatThrownBy(() -> collector(ALL_BUT_WONJU).fetch(null)).isInstanceOf(ApiException.class);
    }

    @Test
    void 같은_호스트는_쉬었다가_부른다() {
        var pacer = new GweduCollector.HostPacer(Duration.ofMillis(300));
        long t = System.nanoTime();
        pacer.await("a.gwe.go.kr");
        pacer.await("b.gwe.go.kr");   // 다른 호스트는 바로
        assertThat(Duration.ofNanos(System.nanoTime() - t)).isLessThan(Duration.ofMillis(250));
        pacer.await("a.gwe.go.kr");
        assertThat(Duration.ofNanos(System.nanoTime() - t)).isGreaterThanOrEqualTo(Duration.ofMillis(290));
    }

    @Test
    void 키_모양() {
        List<String> keys = new ArrayList<>(GweduBoards.ALL.stream().map(GweduBoards.Board::s).collect(Collectors.toSet()));
        assertThat(keys).hasSize(17);   // s 값이 겹치지 않아야 키가 안 섞인다
        assertThat(WONJU.rssUrl()).isEqualTo("https://gwwjed.gwe.go.kr/kwwje/0105/board/2773/rss.do");
        assertThat(WONJU.listUrl()).isEqualTo("https://gwwjed.gwe.go.kr/boardCnts/list.do?boardID=2773&m=0105&s=kwwje&page=1");
    }
}
