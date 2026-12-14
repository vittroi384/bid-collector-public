package kr.aicoschool.bid.collect.detail;

import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 상세 쪽 글 → 마감 시각. 글 줄은 실제 상세 쪽·첨부 공고문(2026-12-14)에서 그대로 옮긴 것과
 * 작업 요청에 적힌 꼴을 함께 쓴다. 파일 테스트는 src/test/resources/{gwtp,msit,gwd}/ 의 실제 쪽 사본.
 */
class DeadlineTextTest {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final LocalDate DEC_1 = LocalDate.of(2026, 12, 1);

    private static Instant kst(int y, int m, int d, int h, int mi, int s) {
        return LocalDateTime.of(y, m, d, h, mi, s).atZone(KST).toInstant();
    }

    private static Instant endOfDay(int y, int m, int d) {
        return kst(y, m, d, 23, 59, 59);
    }

    private static Instant extract(String text) {
        return DeadlineText.extract(text, DEC_1, KST);
    }

    // ── 요청에 적힌 꼴 ──

    @Test
    void 날짜_하나와_시각_까지() {
        assertThat(extract("접수 마감: 2026. 12. 22.(월) 18:00까지")).isEqualTo(kst(2026, 12, 22, 18, 0, 0));
    }

    @Test
    void 점_날짜_기간은_끝날_23시59분59초() {
        assertThat(extract("신청기간 2026.12.01 ~ 2026.12.22")).isEqualTo(endOfDay(2026, 12, 22));
    }

    @Test
    void 하이픈_날짜_기간과_요일_시각() {
        assertThat(extract("접수기간 : 2026-12-01(월) ~ 2026-12-22(월) 17:00")).isEqualTo(kst(2026, 12, 22, 17, 0, 0));
    }

    @Test
    void 연도_없는_끝날은_게시일로_연도를_정하고_지났으면_다음_해() {
        assertThat(extract("모집기간 ~ 1월 6일")).isEqualTo(endOfDay(2027, 1, 6));
        assertThat(extract("모집기간 ~ 12월 20일")).isEqualTo(endOfDay(2026, 12, 20));
    }

    @Test
    void 연도_없는_끝날은_앞_날짜의_연도를_따른다() {
        // 실제: 과기정통부 첨부 공고문(연구보안 전담기관 지정계획)
        assertThat(DeadlineText.extract("ㅇ 2026년 11월 13일(금) ~ 11월 20일(금) : 신청서 접수", LocalDate.of(2026, 11, 13), KST))
                .isEqualTo(endOfDay(2026, 11, 20));
        assertThat(extract("접수기간: 2026. 12. 15. ~ 1. 9.(금) 18:00")).isEqualTo(kst(2027, 1, 9, 18, 0, 0));
    }

    // ── 실제 쪽에서 옮긴 줄 ──

    @Test
    void 강원TP_한글_날짜와_시() {
        assertThat(extract("○ 모집(신청)기간 : 2026년 12월 7일(월)~2027년 1월 6일(수) 17시까지"))
                .isEqualTo(kst(2027, 1, 6, 17, 0, 0));
    }

    @Test
    void 강원TP_물결_뒤_날짜_하나() {
        assertThat(DeadlineText.extract("￮ 모집기간: ~ 2026. 10. 8.(목)", LocalDate.of(2026, 9, 21), KST))
                .isEqualTo(endOfDay(2026, 10, 8));
    }

    @Test
    void 강원TP_제목의_두자리_연도_마감() {
        assertThat(DeadlineText.extract("2027년도 스마트공장 보급·확산사업 모집 공고(~27년 1월 6일 마감)", LocalDate.of(2026, 11, 24), KST))
                .isEqualTo(endOfDay(2027, 1, 6));
    }

    @Test
    void 과기정통부_쉼표_뒤_시() {
        assertThat(extract("○ (접수기간) 2026. 12. 4.(금) ~ 2027. 1. 4.(월), 14시까지")).isEqualTo(kst(2027, 1, 4, 14, 0, 0));
    }

    @Test
    void 과기정통부_따옴표_두자리_연도() {
        assertThat(DeadlineText.extract("ㅇ (참가신청 기간) ’26.12.11.(금) 13:00 ~ ’27.1.7.(목) 18:00", LocalDate.of(2026, 12, 11), KST))
                .isEqualTo(kst(2027, 1, 7, 18, 0, 0));
    }

    @Test
    void 과기정통부_표_한_줄() {
        assertThat(DeadlineText.extract("| 연구책임자 신청 기간 | 2026.12.4(금) ~ 2026.12.28.(월) 12:00까지 |", LocalDate.of(2026, 12, 4), KST))
                .isEqualTo(kst(2026, 12, 28, 12, 0, 0));
    }

    @Test
    void 강원도청_첨부의_공고_접수() {
        assertThat(DeadlineText.extract("○ ( 공고‧접수 ) '26. 12. 10.(목) ~ '27. 1. 8.(금)", LocalDate.of(2026, 12, 10), KST))
                .isEqualTo(endOfDay(2027, 1, 8));
    }

    @Test
    void 오후_시각과_24시() {
        assertThat(extract("제출기한: 2026. 12. 22.(화) 오후 6시까지")).isEqualTo(kst(2026, 12, 22, 18, 0, 0));
        assertThat(extract("접수 마감 2026.12.22 24:00")).isEqualTo(endOfDay(2026, 12, 22));
    }

    @Test
    void 부터_까지_기간() {
        assertThat(extract("신청 기간: 2026. 12. 1.부터 2026. 12. 19.까지")).isEqualTo(endOfDay(2026, 12, 19));
    }

    @Test
    void 머리_줄_아래의_날짜() {
        assertThat(extract("□ 신청기간\n○ 2026. 12. 3.(목) ~ 12. 24.(목) 16:00")).isEqualTo(kst(2026, 12, 24, 16, 0, 0));
    }

    // ── 고르기: 접수 줄이 다른 날짜보다 먼저 ──

    @Test
    void 사업기간과_공고일은_건너뛰고_접수_줄을_쓴다() {
        String text = """
                공고일: 2026. 12. 1.
                사업기간: 2027. 1. 1. ~ 2027. 12. 31.
                교육기간: 2026. 12. 10. ~ 12. 12.
                접수기간: 2026. 12. 1. ~ 2026. 12. 15. 18:00
                """;
        assertThat(extract(text)).isEqualTo(kst(2026, 12, 15, 18, 0, 0));
    }

    @Test
    void 공고_기간_줄보다_참가신청_줄() {
        String text = """
                ㅇ (공고 기간) ’26.12.11.(금) 13:00 ~ ’27.1.10.(목) 18:00
                ㅇ (참가신청 기간) ’26.12.11.(금) 13:00 ~ ’27.1.7.(목) 18:00
                """;
        assertThat(DeadlineText.extract(text, LocalDate.of(2026, 12, 11), KST)).isEqualTo(kst(2027, 1, 7, 18, 0, 0));
    }

    // ── 확실하지 않으면 null ──

    @Test
    void 끝이_없는_기간은_null() {
        // 실제: 강원TP 정보보호 지원사업
        assertThat(DeadlineText.extract("접수 기간: 2026. 11. 17.부터 예산 소진 시까지", LocalDate.of(2026, 11, 17), KST)).isNull();
    }

    @Test
    void 접수_말이_없는_날짜는_보지_않는다() {
        assertThat(extract("일 시: 2026. 10. 20.(화) ~ 10. 21.(수), 2일간")).isNull();
        assertThat(extract("7. 사업기간 : 2026년 12월 ~ 2027년 2월(3개월)")).isNull();
        assertThat(extract("2026년 12월 14일\n강원특별자치도지사")).isNull();
    }

    @Test
    void 날짜_하나에_마감_말이_없으면_null() {
        assertThat(extract("신청서 접수 2026. 12. 22.")).isNull();
    }

    @Test
    void 월만_있는_일정은_null() {
        assertThat(extract("② 신청접수 ('26. 12~'27. 1.)")).isNull();
    }

    @Test
    void 게시일과_너무_먼_날짜는_null() {
        assertThat(extract("접수 마감: 2024. 1. 5.까지")).isNull();
        assertThat(extract("접수 마감: 2029. 1. 5.까지")).isNull();
    }

    @Test
    void 빈_글은_null() {
        assertThat(extract("")).isNull();
        assertThat(DeadlineText.extract(null, DEC_1, KST)).isNull();
    }

    // ── 실제 쪽 파일 ──

    private static String resource(String path) throws IOException {
        try (var in = DeadlineTextTest.class.getResourceAsStream(path)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static Instant fromHtml(String path, String selector, LocalDate posted) throws IOException {
        return DeadlineText.extract(DetailText.of(Jsoup.parse(resource(path)).selectFirst(selector)), posted, KST);
    }

    @Test
    void 강원TP_실제_상세_쪽() throws IOException {
        assertThat(fromHtml("/gwtp/detail-3740.html", "td.img_td", LocalDate.of(2026, 11, 24))).isEqualTo(kst(2027, 1, 6, 17, 0, 0));
        assertThat(fromHtml("/gwtp/detail-3530.html", "td.img_td", LocalDate.of(2026, 9, 21))).isEqualTo(endOfDay(2026, 10, 8));
        // 예산 소진 시까지 → 마감 없음
        assertThat(fromHtml("/gwtp/detail-3716.html", "td.img_td", LocalDate.of(2026, 11, 17))).isNull();
    }

    @Test
    void 과기정통부_실제_상세_쪽_본문에는_접수_기간이_없다() throws IOException {
        for (String n : new String[]{"3186916", "3186918", "3186919", "3186920", "3186922"}) {
            assertThat(fromHtml("/msit/detail-" + n + ".html", "div.view_cont", LocalDate.of(2026, 12, 4))).as(n).isNull();
        }
    }

    @Test
    void 과기정통부_실제_첨부_공고문() throws IOException {
        assertThat(DeadlineText.extract(resource("/msit/attach-55808.md"), LocalDate.of(2026, 12, 4), KST))
                .isEqualTo(kst(2027, 1, 4, 14, 0, 0));
        assertThat(DeadlineText.extract(resource("/msit/attach-55900.md"), LocalDate.of(2026, 12, 11), KST))
                .isEqualTo(kst(2027, 1, 7, 18, 0, 0));
        assertThat(DeadlineText.extract(resource("/msit/attach-55803.md"), LocalDate.of(2026, 12, 4), KST))
                .isEqualTo(kst(2026, 12, 28, 12, 0, 0));
        // 상반기·하반기 마감이 따로 있는 공고: 먼저 나오는 접수 마감(상반기 국내)
        assertThat(DeadlineText.extract(resource("/msit/attach-55844.md"), LocalDate.of(2026, 12, 11), KST))
                .isEqualTo(kst(2027, 1, 12, 17, 0, 0));
        assertThat(DeadlineText.extract(resource("/msit/attach-55603.md"), LocalDate.of(2026, 11, 13), KST))
                .isEqualTo(kst(2026, 11, 20, 18, 0, 0)); // "제출 기간 : … 18시까지" 줄이 일정표보다 먼저
    }

    @Test
    void 강원도청_실제_상세_쪽_본문은_요약뿐이라_null() throws IOException {
        for (String n : new String[]{"273661", "273713", "273715", "273718", "273720"}) {
            assertThat(fromHtml("/gwd/detail-" + n + ".html", "div.skinTb-conts", LocalDate.of(2026, 12, 10))).as(n).isNull();
        }
    }

    // ── 그림 글자 읽기(OCR) 결과 글: 실제 강원TP 본문 그림을 Tesseract 로 읽어 저장한 것 ──

    @Test
    void 강원TP_본문_그림_OCR_글() throws IOException {
        // "ㅇ 모집기간 : 2026년 4월 28일 마감"
        assertThat(DeadlineText.extract(resource("/gwtp/ocr-2897.txt"), LocalDate.of(2026, 4, 8), KST)).isEqualTo(endOfDay(2026, 4, 28));
        // 상시 입주 모집: 접수 날짜가 없다
        assertThat(DeadlineText.extract(resource("/gwtp/ocr-2909.txt"), LocalDate.of(2026, 4, 14), KST)).isNull();
    }
}
