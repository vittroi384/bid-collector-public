package kr.aicoschool.bid.collect.gwedu;

import kr.aicoschool.bid.collect.ApiException;
import kr.aicoschool.bid.collect.detail.DeadlineText;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 실제 쪽(2026-12-14, docs/edu-boards.md 조사 때 받은 것)에서 필요한 부분만 잘라 둔 사본으로 테스트한다: src/test/resources/gwedu/.
 * 작성자 이름·전화·메일은 지웠다.
 */
class GweduPagesTest {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    static byte[] fixture(String name) throws IOException {
        try (var in = GweduPagesTest.class.getResourceAsStream("/gwedu/" + name)) {
            return in.readAllBytes();
        }
    }

    @Test
    void 지원청_목록_첫_쪽() throws IOException {
        List<GweduPages.Post> posts = GweduPages.boardList(fixture("wonju-list.html"), "https://gwwjed.gwe.go.kr/boardCnts/list.do");
        assertThat(posts).hasSize(10);
        assertThat(posts.getFirst()).isEqualTo(new GweduPages.Post("7722106", "2027학년도 체육복(동복·하복) 학교주관구매 입찰공고", LocalDate.of(2026, 12, 11)));
        assertThat(posts.get(1).title()).isEqualTo("[공고]2026 진광고 AI 융합교실 인테리어 공사 소액 수의 견적 제출 안내 공고");
        assertThat(posts).allSatisfy(p -> assertThat(p.posted()).isNotNull());

        // 다른 지원청도 같은 CMS
        assertThat(GweduPages.boardList(fixture("cheorwon-list.html"), "https://gwcwed.gwe.go.kr/")).hasSize(10)
                .allSatisfy(p -> assertThat(p.seq()).matches("\\d+"));
        assertThat(GweduPages.boardList(fixture("chuncheon-list.html"), "https://gwcce.gwe.go.kr/")).hasSize(10);
    }

    @Test
    void 지원청_RSS는_제목과_글번호만() throws IOException {
        List<GweduPages.Post> posts = GweduPages.rss(fixture("wonju-rss.xml"));
        assertThat(posts).hasSize(20);
        assertThat(posts.get(1)).isEqualTo(new GweduPages.Post("7722088", "[공고]2026 진광고 AI 융합교실 인테리어 공사 소액 수의 견적 제출 안내 공고", null));
        assertThat(GweduPages.rss(fixture("cheorwon-rss.xml"))).hasSize(20);
    }

    @Test
    void RSS_와_목록_합치기_같은_글번호는_한_건() throws IOException {
        var merged = GweduCollector.merge(GweduPages.rss(fixture("wonju-rss.xml")),
                GweduPages.boardList(fixture("wonju-list.html"), "https://gwwjed.gwe.go.kr/"));
        assertThat(merged).hasSize(20);
        assertThat(merged.subList(0, 10)).allSatisfy(p -> assertThat(p.posted()).isNotNull());
        assertThat(merged.subList(10, 20)).allSatisfy(p -> assertThat(p.posted()).isNull());
        // 한쪽이 실패해도 다른 쪽으로
        assertThat(GweduCollector.merge(null, GweduPages.boardList(fixture("wonju-list.html"), "https://gwwjed.gwe.go.kr/"))).hasSize(10);
        assertThat(GweduCollector.merge(GweduPages.rss(fixture("wonju-rss.xml")), null)).hasSize(20);
    }

    @Test
    void 도교육청_목록은_고정_공지를_뺀다() throws IOException {
        List<GweduPages.Post> posts = GweduPages.gweList(fixture("gwe-list.html"), GweduBoards.GWE_LIST);
        assertThat(posts).hasSize(10);
        assertThat(posts.getFirst()).isEqualTo(new GweduPages.Post("58709",
                "[횡성교육지원청]2026학년도 횡성 겨울방학 중 초등돌봄교육 위탁 용역 입찰 재공고", LocalDate.of(2026, 12, 14)));
        assertThat(posts).noneMatch(p -> p.seq().equals("26286"));   // 2024년 고정 공지
        assertThat(posts).allSatisfy(p -> assertThat(p.title()).doesNotContain("NEW"));
    }

    @Test
    void 목록_표가_없으면_화면이_바뀐_것() {
        assertThatThrownBy(() -> GweduPages.boardList("<html><body>점검 중</body></html>".getBytes(), "https://x/"))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> GweduPages.gweList("<html></html>".getBytes(), "https://x/"))
                .isInstanceOf(ApiException.class);
    }

    private static Instant kst(String local) {
        return java.time.LocalDateTime.parse(local).atZone(KST).toInstant();
    }

    @Test
    void 지원청_상세에서_나라장터_번호와_마감() throws IOException {
        var d = GweduPages.detail(fixture("wonju-view-7722088.html"), "https://gwwjed.gwe.go.kr/boardCnts/view.do");
        assertThat(d.title()).isEqualTo("[공고]2026 진광고 AI 융합교실 인테리어 공사 소액 수의 견적 제출 안내 공고");
        assertThat(d.posted()).isEqualTo(LocalDate.of(2026, 12, 11));
        assertThat(GweduPages.g2bNo(d.text())).isEqualTo("R26BK01898979");
        // "제안서 및 가격입찰서 제출기간 : 2026.12.14(월) 10:00 ~ 2026.12.17.(목) 10:00"
        assertThat(DeadlineText.extract(d.text(), d.posted(), KST)).isEqualTo(kst("2026-12-17T10:00"));

        var yw = GweduPages.detail(fixture("yeongwol-view-7721727.html"), "https://gwywed.gwe.go.kr/");
        assertThat(GweduPages.g2bNo(yw.text())).isEqualTo("R26BK01880147");
        assertThat(DeadlineText.extract(yw.text(), yw.posted(), KST)).isEqualTo(kst("2026-12-17T14:00"));

        // "견적제출기간: 2026.12.04(금)14:00~12.14(월)14:00" (끝 날짜에 연도 없음)
        var cc = GweduPages.detail(fixture("chuncheon-view-7720936.html"), "https://gwcce.gwe.go.kr/");
        assertThat(GweduPages.g2bNo(cc.text())).isEqualTo("R26BK01879313");
        assertThat(DeadlineText.extract(cc.text(), cc.posted(), KST)).isEqualTo(kst("2026-12-14T14:00"));
    }

    @Test
    void 도교육청_상세에서_나라장터_번호와_마감() throws IOException {
        var d = GweduPages.detail(fixture("gwe-view-58645.html"), GweduBoards.gweViewUrl("58645"));
        assertThat(d.title()).isEqualTo("[고성교육지원청] 2027년 아야진초 외 9교(2권역) 소방안전관리대행 용역 소액수의 견적제출 공고");
        assertThat(d.posted()).isEqualTo(LocalDate.of(2026, 12, 10));
        assertThat(GweduPages.g2bNo(d.text())).isEqualTo("R26BK01891774");
        assertThat(DeadlineText.extract(d.text(), d.posted(), KST)).isEqualTo(kst("2026-12-15T10:00"));

        var d2 = GweduPages.detail(fixture("gwe-view-58653.html"), GweduBoards.gweViewUrl("58653"));
        assertThat(GweduPages.g2bNo(d2.text())).isEqualTo("R26BK01896069");
        assertThat(DeadlineText.extract(d2.text(), d2.posted(), KST)).isEqualTo(kst("2026-12-17T10:10"));
    }

    @Test
    void 나라장터_번호는_차수를_떼고_다른_글자에_붙은_것은_안_읽는다() {
        assertThat(GweduPages.g2bNo("공고번호: R26BK01898979-000")).isEqualTo("R26BK01898979");
        assertThat(GweduPages.g2bNo("(입찰공고번호: R26BK01859775-000)")).isEqualTo("R26BK01859775");
        assertThat(GweduPages.g2bNo("XR26BK01898979")).isNull();
        assertThat(GweduPages.g2bNo("R26BK018989791")).isNull();
        assertThat(GweduPages.g2bNo("번호 없음")).isNull();
        assertThat(GweduPages.g2bNo(null)).isNull();
    }

    @Test
    void RSS_제목의_두_번_이스케이프된_공백을_푼다() {
        // 12-14 실제 수집: 영월 RSS 제목에 "&amp;nbsp;" 가 그대로 왔다(목록 쪽은 "&nbsp;")
        String rss = """
                <rss version="2.0"><channel><item>
                <title><![CDATA[[1권역,2권역] 소방시설 점검 및 안전관리대행 용역 &amp;nbsp;견적제출 안내 공고]]></title>
                <link>https://gwywed.gwe.go.kr/boardCnts/view.do?boardID=1691&amp;boardSeq=7722080&amp;lev=0&amp;m=020301&amp;s=gwywed</link>
                </item></channel></rss>""";
        assertThat(GweduPages.rss(rss.getBytes(java.nio.charset.StandardCharsets.UTF_8)))
                .containsExactly(new GweduPages.Post("7722080", "[1권역,2권역] 소방시설 점검 및 안전관리대행 용역 견적제출 안내 공고", null));
    }

    @Test
    void 삼십일_넘은_글은_빼고_RSS에만_있는_글은_목록이_오래됐으면_같이_뺀다() throws IOException {
        var list = GweduPages.boardList(fixture("wonju-list.html"), "https://gwwjed.gwe.go.kr/");   // 12-11 ~ 12-02
        var merged = GweduCollector.merge(GweduPages.rss(fixture("wonju-rss.xml")), list);
        // 목록 가장 오래된 글(12-02)이 기준일 안 → RSS 에만 있는 글도 남김
        assertThat(GweduCollector.recentOnly(merged, list, LocalDate.of(2026, 11, 14))).hasSize(20);
        // 기준일이 12-05 면 그보다 앞 글은 빠지고, RSS 에만 있는 글(12-02 보다 오래됨)도 빠진다
        var cut = GweduCollector.recentOnly(merged, list, LocalDate.of(2026, 12, 5));
        assertThat(cut).isNotEmpty().allSatisfy(p -> assertThat(p.posted()).isAfterOrEqualTo(LocalDate.of(2026, 12, 5)));
        // 목록을 못 받았으면 RSS 글은 남긴다(상세에서 날짜를 읽음)
        assertThat(GweduCollector.recentOnly(GweduPages.rss(fixture("wonju-rss.xml")), null, LocalDate.of(2026, 12, 5))).hasSize(20);
    }
}
