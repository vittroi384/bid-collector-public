package kr.aicoschool.bid.collect.gwd;

import kr.aicoschool.bid.collect.ApiException;
import kr.aicoschool.bid.config.BidProperties;
import kr.aicoschool.bid.notice.NoticeDraft;
import kr.aicoschool.bid.notice.Tags;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GwdCollectorTest {

    private final GwdCollector collector = new GwdCollector(RestClient.create(),
            new BidProperties(ZoneId.of("Asia/Seoul"), new BidProperties.Collect("", 7, 60),
                    new BidProperties.Keys("", "", "")), null, new kr.aicoschool.bid.collect.detail.Ocr("없는-ocr-명령", ""));

    // 명세 기준 예시, 실제 응답 아님 (docs/sources-extra.md C 에 적힌 RSS 1.0 모양으로 만든 것)
    private static final String RSS = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#" xmlns="http://purl.org/rss/1.0/"
                     xmlns:dc="http://purl.org/dc/elements/1.1/">
              <channel rdf:about="https://state.gwd.go.kr/portal/bulletin/notification">
                <title>공고/고시</title>
                <link>https://state.gwd.go.kr/portal/bulletin/notification</link>
                <description></description>
                <items><rdf:Seq><rdf:li rdf:resource="/portal/bulletin/notification?articleSeq=1234567"/></rdf:Seq></items>
              </channel>
              <item rdf:about="/portal/bulletin/notification?articleSeq=1234567">
                <title>2027년 마을기업 육성사업 공모 공고</title>
                <link>/portal/bulletin/notification?articleSeq=1234567</link>
                <description></description>
                <dc:date>2026-12-14</dc:date>
                <dc:creator>사회적경제과</dc:creator>
              </item>
              <item rdf:about="/portal/bulletin/notification?articleSeq=1234568">
                <title>도로구역 변경 고시</title>
                <link>/portal/bulletin/notification?articleSeq=1234568</link>
                <dc:date>2026-12-13</dc:date>
              </item>
            </rdf:RDF>
            """;

    @Test
    void RSS_1_0_을_공고로() {
        List<NoticeDraft> drafts = collector.parse(RSS.getBytes(StandardCharsets.UTF_8));
        assertThat(drafts).hasSize(2);
        NoticeDraft d = drafts.getFirst();
        assertThat(d.sourceKey()).isEqualTo("1234567");
        assertThat(d.title()).isEqualTo("2027년 마을기업 육성사업 공모 공고");
        assertThat(d.detailUrl()).isEqualTo("https://state.gwd.go.kr/portal/bulletin/notification?articleSeq=1234567");
        assertThat(d.demandOrg()).isEqualTo("사회적경제과");
        assertThat(d.postedAt()).isEqualTo(Instant.parse("2026-12-13T15:00:00Z"));
        assertThat(d.tags()).containsExactly(Tags.GANGWON);
        assertThat(drafts.get(1).demandOrg()).isNull();
    }

    @Test
    void 키가_없어도_늘_켜져_있다() {
        assertThat(collector.enabled()).isTrue();
    }

    @Test
    void RSS_가_아니면_재시도하는_오류() {
        byte[] html = "<html><body>서비스 점검 중입니다</body></html>".getBytes(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> collector.parse(html))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("점검")
                .matches(e -> ((ApiException) e).retryable());
    }

    // ── 상세 쪽(실제 쪽에서 게시물 표만 잘라 둔 사본: src/test/resources/gwd/detail-*.html) ──

    private static byte[] resource(String path) throws java.io.IOException {
        try (var in = GwdCollectorTest.class.getResourceAsStream(path)) {
            return in.readAllBytes();
        }
    }

    @Test
    void 상세_쪽_본문은_요약뿐이라_마감일을_추측하지_않는다() throws java.io.IOException {
        // 모집 공고(273661)도 본문엔 접수 기간이 없고 첨부(hwpx)에만 있다. 273720 의 "사업기간" 은 마감이 아니다
        for (String n : List.of("273661", "273715", "273720")) {
            assertThat(collector.parseDetail(resource("/gwd/detail-" + n + ".html"), GwdCollector.ORIGIN,
                    java.time.LocalDate.of(2026, 12, 10))).as(n).isNull();
        }
    }

    @Test
    void 본문에_접수_기간이_있으면_읽는다() {
        String html = "<div class='skinTb-td skinTb-conts'>모집 공고<br>○ 신청기간 : 2026. 12. 15.(화) ~ 2027. 1. 8.(금) 18:00<br></div>";
        assertThat(collector.parseDetail(html.getBytes(StandardCharsets.UTF_8), GwdCollector.ORIGIN, java.time.LocalDate.of(2026, 12, 10)))
                .isEqualTo(Instant.parse("2027-01-08T09:00:00Z"));
    }

    // ── 첨부 hwpx ──

    @Test
    void 상세_쪽의_첫_hwpx_첨부_주소() throws java.io.IOException {
        String url = "https://state.gwd.go.kr/portal/bulletin/notification?articleSeq=273661";
        assertThat(GwdCollector.hwpxUrl(GwdCollector.page(resource("/gwd/detail-273661.html"), url)))
                .isEqualTo("https://state.gwd.go.kr/egf/bp/common/front/268556/download");
        // pdf 만 있는 글(273720)은 읽을 첨부가 없다
        assertThat(GwdCollector.hwpxUrl(GwdCollector.page(resource("/gwd/detail-273720.html"), url))).isNull();
    }

    /** 테스트용 작은 hwpx: 실제 hwpx 처럼 zip 안에 Contents/sectionN.xml(문단 hp:p, 글 hp:t). */
    private static byte[] hwpx(java.util.Map<String, String> entries) throws java.io.IOException {
        var out = new java.io.ByteArrayOutputStream();
        try (var zip = new java.util.zip.ZipOutputStream(out)) {
            for (var e : entries.entrySet()) {
                zip.putNextEntry(new java.util.zip.ZipEntry(e.getKey()));
                zip.write(e.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return out.toByteArray();
    }

    private static String para(String text) {
        return "<hp:p><hp:run><hp:t>" + text + "</hp:t></hp:run></hp:p>";
    }

    @Test
    void hwpx_구역을_번호_순서로_문단마다_한_줄() throws java.io.IOException {
        var entries = new java.util.LinkedHashMap<String, String>();
        entries.put("mimetype", "application/hwp+zip");
        // zip 안 순서가 뒤섞여도 section 번호 순서로
        entries.put("Contents/section1.xml", "<hs:sec>" + para("둘째 구역") + "</hs:sec>");
        entries.put("Contents/section0.xml", "<hs:sec>" + para("공고 &amp; 안내")
                // 표 칸 안 문단: "접수기간" 칸과 날짜 칸이 따로 줄이 된다
                + "<hp:p><hp:run><hp:tbl><hp:tc>" + para("접수기간") + "</hp:tc><hp:tc>"
                + para("2026. 12. 14.(월) ~ 12. 30.(수) 18:00까지") + "</hp:tc></hp:tbl></hp:run></hp:p></hs:sec>");
        String text = Hwpx.text(hwpx(entries));
        assertThat(text).isEqualTo("공고 & 안내\n접수기간\n2026. 12. 14.(월) ~ 12. 30.(수) 18:00까지\n둘째 구역\n");
        assertThat(kr.aicoschool.bid.collect.detail.DeadlineText.extract(text, java.time.LocalDate.of(2026, 12, 14), ZoneId.of("Asia/Seoul")))
                .isEqualTo(Instant.parse("2026-12-30T09:00:00Z"));
    }

    @Test
    void hwpx_가_아니거나_너무_크면_null() throws java.io.IOException {
        assertThat(Hwpx.text("<html>점검 중</html>".getBytes(StandardCharsets.UTF_8))).isNull();
        assertThat(Hwpx.text(hwpx(java.util.Map.of("mimetype", "x")))).isNull();
        assertThat(Hwpx.text(new byte[Hwpx.MAX_FILE + 1])).isNull();
        assertThat(Hwpx.text(null)).isNull();
    }

    @Test
    void 실제_첨부_공고문_글에서_마감일() throws java.io.IOException {
        // 실제 hwpx 에서 Hwpx.text 로 뽑은 글(개인정보 지운 앞부분): src/test/resources/gwd/attach-*.txt
        ZoneId kst = ZoneId.of("Asia/Seoul");
        assertThat(kr.aicoschool.bid.collect.detail.DeadlineText.extract(
                new String(resource("/gwd/attach-268556.txt"), StandardCharsets.UTF_8), java.time.LocalDate.of(2026, 12, 10), kst))
                .isEqualTo(Instant.parse("2027-01-08T14:59:59Z")); // '26. 12. 10.(목) ~ '27. 1. 8.(금)
        assertThat(kr.aicoschool.bid.collect.detail.DeadlineText.extract(
                new String(resource("/gwd/attach-268696.txt"), StandardCharsets.UTF_8), java.time.LocalDate.of(2026, 12, 14), kst))
                .isEqualTo(Instant.parse("2026-12-30T09:00:00Z")); // 공고 및 접수기간 … 12. 30.(수) 18:00까지
        // "공모기간 … 12. 31.(목)" 줄은 접수 말이 없어 건너뛰고 "제출기간 … 18:00" 줄을 쓴다
        assertThat(kr.aicoschool.bid.collect.detail.DeadlineText.extract(
                new String(resource("/gwd/attach-268693.txt"), StandardCharsets.UTF_8), java.time.LocalDate.of(2026, 12, 14), kst))
                .isEqualTo(Instant.parse("2026-12-31T09:00:00Z"));
    }

    // ── PDF 첨부 ──

    @Test
    void 글_층이_있는_PDF_는_그_글로_읽고_OCR_하지_않는다() throws java.io.IOException {
        // 실제 강원도청 첨부(항만개발사업 실시계획 승인 공고, 2026-12-11): 글 층 있음, 접수 기간 없음
        byte[] pdf = resource("/gwd/attach-268702.pdf");
        assertThat(Pdf.text(pdf)).contains("비관리청 항만개발사업 실시계획 승인 공고");
        var ocr = new kr.aicoschool.bid.collect.detail.FakeOcr("접수기간: 2026. 12. 15. ~ 12. 24. 18:00");
        var d = new GwdCollector(RestClient.create(), props(), null, ocr).pdfDeadline(pdf, java.time.LocalDate.of(2026, 12, 11));
        assertThat(d.deadline()).isNull();
        assertThat(d.ocr()).isFalse();
        assertThat(ocr.seen).isEmpty();
    }

    /** 글 층 없는 PDF(스캔본 흉내): 빈 쪽 두 장. */
    private static byte[] scannedPdf() throws java.io.IOException {
        try (var doc = new org.apache.pdfbox.pdmodel.PDDocument()) {
            doc.addPage(new org.apache.pdfbox.pdmodel.PDPage());
            doc.addPage(new org.apache.pdfbox.pdmodel.PDPage());
            var out = new java.io.ByteArrayOutputStream();
            doc.save(out);
            return out.toByteArray();
        }
    }

    @Test
    void 글_층이_없는_PDF_는_쪽을_그림으로_그려_OCR_하고_표시한다() throws java.io.IOException {
        byte[] pdf = scannedPdf();
        assertThat(Pdf.text(pdf)).isNull();
        // 첫 쪽에서 못 찾고 둘째 쪽에서 찾음
        var ocr = new kr.aicoschool.bid.collect.detail.FakeOcr("붙임 참조", "ㅇ 접수기간 : 2026. 12. 15.(화) ~ 12. 24.(목) 18:00까지");
        var d = new GwdCollector(RestClient.create(), props(), null, ocr).pdfDeadline(pdf, java.time.LocalDate.of(2026, 12, 14));
        assertThat(d.deadline()).isEqualTo(Instant.parse("2026-12-24T09:00:00Z"));
        assertThat(d.ocr()).isTrue();
        assertThat(ocr.seen).hasSize(2);
    }

    @Test
    void OCR_이_꺼져_있으면_스캔본_PDF_는_마감일_없음() throws java.io.IOException {
        var off = new kr.aicoschool.bid.collect.detail.Ocr("없는-ocr-명령", "");
        var d = new GwdCollector(RestClient.create(), props(), null, off).pdfDeadline(scannedPdf(), java.time.LocalDate.of(2026, 12, 14));
        assertThat(d.deadline()).isNull();
    }

    @Test
    void 첨부_PDF_주소() throws java.io.IOException {
        String url = "https://state.gwd.go.kr/portal/bulletin/notification?articleSeq=273720";
        assertThat(GwdCollector.attachUrl(GwdCollector.page(resource("/gwd/detail-273720.html"), url), "pdf"))
                .isEqualTo("https://state.gwd.go.kr/egf/bp/common/front/268702/download");
    }

    private static BidProperties props() {
        return new BidProperties(ZoneId.of("Asia/Seoul"), new BidProperties.Collect("", 7, 60), new BidProperties.Keys("", "", ""));
    }
}
