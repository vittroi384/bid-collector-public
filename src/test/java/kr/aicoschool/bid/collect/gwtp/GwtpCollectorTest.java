package kr.aicoschool.bid.collect.gwtp;

import kr.aicoschool.bid.collect.ApiException;
import kr.aicoschool.bid.config.BidProperties;
import kr.aicoschool.bid.notice.NoticeDraft;
import kr.aicoschool.bid.notice.Tags;
import kr.aicoschool.bid.collect.detail.DetailDeadlines;
import kr.aicoschool.bid.notice.NoticeRepository;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** 실제 목록 쪽(2026-12-14)에서 표만 잘라 둔 사본으로 테스트한다: src/test/resources/gwtp/. */
class GwtpCollectorTest {

    private final GwtpCollector collector = new GwtpCollector(RestClient.create(),
            new BidProperties(ZoneId.of("Asia/Seoul"), new BidProperties.Collect("", 7, 60),
                    new BidProperties.Keys("", "", "")), null, new kr.aicoschool.bid.collect.detail.Ocr("없는-ocr-명령", ""));

    private byte[] fixture(String name) throws IOException {
        try (var in = getClass().getResourceAsStream("/gwtp/" + name)) {
            return in.readAllBytes();
        }
    }

    @Test
    void 모집공고_공지행과_일반행() throws IOException {
        String url = GwtpCollector.LIST.formatted("sub01b");
        List<NoticeDraft> drafts = collector.parse(fixture("sub01b.html"), "sub01b", url);
        // 공지 2행 + 일반 3행
        assertThat(drafts).hasSize(5);

        NoticeDraft notice = drafts.getFirst();
        assertThat(notice.sourceKey()).isEqualTo("sub01b-3784");
        assertThat(notice.title()).isEqualTo("2026년 소재부품장비 선도기업 육성 지원사업 위탁정산 회계법인 모집 연장 공고");
        assertThat(notice.demandOrg()).isEqualTo("기업지원단 기업지원팀");
        assertThat(notice.kind()).isEqualTo("모집공고");
        assertThat(notice.postedAt()).isEqualTo(Instant.parse("2026-12-08T15:00:00Z"));
        assertThat(notice.detailUrl()).startsWith("https://www.gwtp.or.kr/gwtp/bbsNew_view.php?bbs_data=");
        assertThat(notice.tags()).containsExactly(Tags.GANGWON);

        NoticeDraft normal = drafts.get(2);
        assertThat(normal.sourceKey()).isEqualTo("sub01b-3761");
        assertThat(normal.title()).isEqualTo("2026년 지역 디지털 선도 프로젝트 기획연구회 모집 공고");
        assertThat(normal.demandOrg()).isEqualTo("강원디지털혁신센터 디지털기획팀");
    }

    @Test
    void 계약공고는_구분을_종류에_붙인다() throws IOException {
        String url = GwtpCollector.LIST.formatted("sub01c");
        List<NoticeDraft> drafts = collector.parse(fixture("sub01c.html"), "sub01c", url);
        assertThat(drafts).hasSize(4);
        assertThat(drafts.getFirst().sourceKey()).isEqualTo("sub01c-3795");
        assertThat(drafts.getFirst().kind()).isEqualTo("계약공고 · 평가결과");
        NoticeDraft last = drafts.getLast();
        assertThat(last.title()).isEqualTo("액화수소 저장탱크 및 적하역시스템 운영 시나리오 및 KPI 정의 연구용역 입찰공고");
        assertThat(last.kind()).isEqualTo("계약공고 · 용역공고");
        assertThat(last.postedAt()).isEqualTo(Instant.parse("2026-11-11T15:00:00Z"));
    }

    @Test
    void bbs_data_에서_idx_만_꺼낸다() {
        // "idx=3784&startPage=&listNo=&table=cs_bbs_data_new&code=sub01b&..." 를 base64 로 한 값 (실제 링크)
        String href = "bbsNew_view.php?bbs_data=aWR4PTM3ODQmc3RhcnRQYWdlPSZsaXN0Tm89JnRhYmxlPWNzX2Jic19kYXRhX25ldyZjb2RlPXN1YjAxYiZzZWFyY2hfaXRlbT0mc2VhcmNoX29yZGVyPSZ1cmw9c3ViMDFiJmtleXZhbHVlPXN1YjAxJmJic19tYWxuYW1lPQ==||";
        assertThat(GwtpCollector.idx(href)).isEqualTo("3784");
        assertThat(GwtpCollector.idx("bbsNew_view.php?bbs_data=@@@")).isNull();
    }

    @Test
    void 표가_없으면_오류() {
        byte[] html = "<html><body><p>점검 중</p></body></html>".getBytes(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> collector.parse(html, "sub01b", GwtpCollector.LIST.formatted("sub01b")))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("목록 표가 없음");
    }

    @Test
    void 제목_앞_공고번호는_뗀다() {
        // 실제 목록(12-14) 제목 모양
        org.assertj.core.api.Assertions.assertThat(GwtpCollector.cleanTitle(" (2026-240호) 2026년 소재부품장비 위탁정산 모집"))
                .isEqualTo("2026년 소재부품장비 위탁정산 모집");
        org.assertj.core.api.Assertions.assertThat(GwtpCollector.cleanTitle("(2026-228호)2026년 강원 미래모빌리티 모집공고"))
                .isEqualTo("2026년 강원 미래모빌리티 모집공고");
        org.assertj.core.api.Assertions.assertThat(GwtpCollector.cleanTitle("번호 없는 제목")).isEqualTo("번호 없는 제목");
    }

    // ── 상세 쪽(실제 쪽에서 표만 잘라 둔 사본: detail-*.html) ──

    @Test
    void 상세_쪽에서_마감일과_전체_제목() throws IOException {
        var d = collector.parseDetail(fixture("detail-3740.html"), GwtpCollector.ORIGIN, java.time.LocalDate.of(2026, 11, 24));
        assertThat(d.title()).isEqualTo("2027년도 스마트공장 보급·확산사업 모집 공고(~27년 1월 6일 마감)");
        // 본문 "2027년 1월 6일(수) 17시까지" 가 제목(그날 끝)보다 먼저
        assertThat(d.deadline()).isEqualTo(Instant.parse("2027-01-06T08:00:00Z"));

        var cut = collector.parseDetail(fixture("detail-3716.html"), GwtpCollector.ORIGIN, java.time.LocalDate.of(2026, 11, 17));
        // 목록에서 "(공급제품 .." 로 잘린 제목
        assertThat(cut.title()).isEqualTo("2026년 강원 ICT 중소기업 정보보호 지원사업 수요기업 모집 (재)공고 (공급제품 확대)");
        assertThat(cut.deadline()).isNull(); // 예산 소진 시까지
    }

    @Test
    void 본문이_첨부뿐이면_마감일_없음() throws IOException {
        var d = collector.parseDetail(fixture("detail-3784.html"), GwtpCollector.ORIGIN, java.time.LocalDate.of(2026, 12, 9));
        assertThat(d.title()).isEqualTo("2026년 소재부품장비 선도기업 육성 지원사업 위탁정산 회계법인 모집 연장 공고");
        assertThat(d.deadline()).isNull();
        assertThat(collector.parseDetail(fixture("detail-3761.html"), GwtpCollector.ORIGIN, java.time.LocalDate.of(2026, 12, 2)).deadline()).isNull();
    }

    @Test
    void 상세_쪽이_아니면_빈_결과() {
        var d = collector.parseDetail("<html><body>점검 중</body></html>".getBytes(StandardCharsets.UTF_8), GwtpCollector.ORIGIN,
                java.time.LocalDate.of(2026, 12, 9));
        assertThat(d.title()).isNull();
        assertThat(d.deadline()).isNull();
    }

    @Test
    void 수집하면_상세_쪽으로_마감일을_채우고_한_쪽이_실패해도_계속() throws IOException {
        var builder = RestClient.builder();
        var server = MockRestServiceServer.bindTo(builder).ignoreExpectOrder(true).build();
        server.expect(requestTo(GwtpCollector.LIST.formatted("sub01b")))
                .andRespond(withSuccess(fixture("sub01b.html"), MediaType.TEXT_HTML));
        server.expect(requestTo(GwtpCollector.LIST.formatted("sub01c")))
                .andRespond(withSuccess(fixture("sub01c.html"), MediaType.TEXT_HTML));
        byte[] detail = fixture("detail-3740.html");
        // 링크 끝의 "||" 는 %7C 로 보내야 한다(그대로면 주소 오류). 3761(aWR4PTM3NjEm…) 은 서버 오류
        server.expect(ExpectedCount.manyTimes(), requestTo(org.hamcrest.Matchers.containsString("%7C%7C")))
                .andRespond(req -> req.getURI().toString().contains("aWR4PTM3NjEm")
                        ? withServerError().createResponse(req)
                        : withSuccess(detail, MediaType.TEXT_HTML).createResponse(req));

        NoticeRepository repo = mock(NoticeRepository.class);
        when(repo.findBySourceAndSourceKeyIn(any(), any())).thenReturn(List.of());
        BidProperties props = new BidProperties(ZoneId.of("Asia/Seoul"), new BidProperties.Collect("", 7, 60),
                new BidProperties.Keys("", "", ""));
        var details = new DetailDeadlines(repo, props, Clock.fixed(Instant.parse("2026-12-04T03:00:00Z"), ZoneId.of("UTC")));
        // 시각을 12-04 로: 3761(12-02 게시)·3784(12-09 게시) 둘 다 "3일 안" 이라 상세 쪽을 읽는다
        List<NoticeDraft> drafts = new GwtpCollector(builder.build(), props, details, new kr.aicoschool.bid.collect.detail.Ocr("없는-ocr-명령", "")).fetch(null);

        NoticeDraft failed = drafts.stream().filter(d -> d.sourceKey().equals("sub01b-3761")).findFirst().orElseThrow();
        assertThat(failed.deadlineAt()).isNull();
        NoticeDraft ok = drafts.stream().filter(d -> d.sourceKey().equals("sub01b-3784")).findFirst().orElseThrow();
        assertThat(ok.deadlineAt()).isEqualTo(Instant.parse("2027-01-06T08:00:00Z"));
    }

    // ── 본문 그림 OCR (Tesseract 없이 FakeOcr 에 실제 OCR 결과 글을 넣어 테스트) ──

    private static String text(String path) throws IOException {
        try (var in = GwtpCollectorTest.class.getResourceAsStream(path)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static byte[] page(String imgs) {
        return ("<table class='table table-striped'><tr><th>제 목 : (2026-64호) 바이오 전문인력양성 공고</th></tr>"
                + "<tr><td class='img_td'><p>붙임 공고문 참조</p>" + imgs + "</td></tr></table>").getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void 본문_글에_마감이_없으면_그림을_OCR_하고_표시한다() throws IOException {
        String png = "data:image/png;base64," + java.util.Base64.getEncoder().encodeToString(fixture("ocr-2897.png"));
        var ocr = new kr.aicoschool.bid.collect.detail.FakeOcr(text("/gwtp/ocr-2897.txt"));
        var c = new GwtpCollector(RestClient.create(), props(), null, ocr);
        var d = c.detail(page("<img src='" + png + "'>"), GwtpCollector.ORIGIN + "/gwtp/bbsNew_view.php", java.time.LocalDate.of(2026, 4, 8));
        assertThat(d.deadline()).isEqualTo(Instant.parse("2026-04-28T14:59:59Z"));
        assertThat(d.ocr()).isTrue();
        assertThat(ocr.seen).hasSize(1);
        assertThat(ocr.seen.getFirst()).isEqualTo(fixture("ocr-2897.png"));
    }

    @Test
    void 본문_글에서_찾으면_OCR_하지_않는다() throws IOException {
        var ocr = new kr.aicoschool.bid.collect.detail.FakeOcr();
        var d = new GwtpCollector(RestClient.create(), props(), null, ocr)
                .detail(fixture("detail-3740.html"), GwtpCollector.ORIGIN, java.time.LocalDate.of(2026, 11, 24));
        assertThat(d.ocr()).isFalse();
        assertThat(ocr.seen).isEmpty();
    }

    @Test
    void 그림은_박힌_것과_robots_허용_같은_사이트만_3장까지() {
        String data = "data:image/png;base64,iVBORw0KGgo=";
        byte[] body = page("<img src='" + data + "'><img src='" + data + "'>"
                + "<img src='/data/upload/editor/2612/a.jpg'>"           // robots.txt 가 막은 /data/
                + "<img src='https://other.example.com/b.png'>"          // 다른 사이트
                + "<img src='/gwtp/img/c.png'><img src='/gwtp/img/d.png'><img src='/gwtp/img/e.png'>");
        assertThat(GwtpCollector.imageSources(body, GwtpCollector.ORIGIN + "/gwtp/bbsNew_view.php")).containsExactly(
                data, GwtpCollector.ORIGIN + "/gwtp/img/c.png", GwtpCollector.ORIGIN + "/gwtp/img/d.png");
    }

    private static BidProperties props() {
        return new BidProperties(ZoneId.of("Asia/Seoul"), new BidProperties.Collect("", 7, 60), new BidProperties.Keys("", "", ""));
    }
}
