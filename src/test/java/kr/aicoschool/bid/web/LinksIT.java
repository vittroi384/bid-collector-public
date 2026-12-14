package kr.aicoschool.bid.web;

import kr.aicoschool.bid.award.Award;
import kr.aicoschool.bid.award.AwardStore;
import kr.aicoschool.bid.link.DuplicateGroups;
import kr.aicoschool.bid.notice.NoticeDraft;
import kr.aicoschool.bid.notice.Source;
import kr.aicoschool.bid.user.AppUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 연결 기능: 낙찰 결과, 사전규격 → 본공고, 같은 공고 묶기, 첨부파일 (진짜 PostgreSQL). */
class LinksIT extends WebTestBase {

    @Autowired AwardStore awards;
    @Autowired DuplicateGroups duplicates;

    private AppUser member;

    @BeforeEach
    void setUp() {
        jdbc.update("delete from award");
        jdbc.update("delete from notice_dup");
        member = newUser(AppUser.Role.MEMBER);
    }

    private long put(Source source, String key, String title, String org, String demand, Instant deadline, String raw) {
        ingest.ingest(List.of(new NoticeDraft(source, key, title, org, demand, "용역", null,
                Instant.parse("2026-12-01T00:00:00Z"), deadline, "https://example.com/" + key, null, raw, List.of())));
        return jdbc.queryForObject("select id from notice where source = ? and source_key = ?", Long.class, source.name(), key);
    }

    private static Award award(String no, String clsfc, String org, String winner, String amount, String rate, String raw) {
        return new Award(no, "000", clsfc, "000", "용역", "AI 교육 운영 용역", org, "1234567", winner, "1234567890",
                Long.parseLong(amount), rate == null ? null : new BigDecimal(rate), 5,
                Instant.parse("2026-12-10T02:00:00Z"), LocalDate.of(2026, 12, 11), Instant.parse("2026-12-11T00:00:00Z"), raw);
    }

    @Test
    void 낙찰은_다시_넣어도_한_줄이고_바뀐_것만_센다() {
        var first = awards.upsert(List.of(award("R26BK00000001", "0", "강원특별자치도교육청", "(주)가나", "90000000", "88.5", "{\"v\":1}"),
                award("R26BK00000001", "1", "강원특별자치도교육청", "(주)다라", "10000000", "90", "{\"v\":1}")));
        var same = awards.upsert(List.of(award("R26BK00000001", "0", "강원특별자치도교육청", "(주)가나", "90000000", "88.5", "{\"v\":1}")));
        var changed = awards.upsert(List.of(award("R26BK00000001", "0", "강원특별자치도교육청", "(주)가나", "91000000", "88.5", "{\"v\":2}")));
        assertThat(first.inserted()).isEqualTo(2);
        assertThat(same.inserted() + same.updated()).isZero();
        assertThat(changed.updated()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from award", Long.class)).isEqualTo(2);
    }

    @Test
    void 기관별_낙찰_목록과_통계_그리고_공고_상세() throws Exception {
        long id = put(Source.G2B, "R26BK00000002", "AI 교육 운영 용역", "강원특별자치도교육청", null, null, "{\"bidNtceNo\":\"R26BK00000002\"}");
        awards.upsert(List.of(
                award("R26BK00000002", "0", "춘천교육지원청", "(주)가나", "90000000", "88.5", "{}"),
                award("R26BK00000003", "0", "강원특별자치도교육청", "(주)가나", "50000000", "90.5", "{}"),
                award("R26BK00000004", "0", "서울특별시", "(주)마바", "10000000", null, "{}")));

        // 공고기관(공고 쪽)이나 수요기관(낙찰 쪽) 어느 쪽 이름이든 찾는다
        mvc.perform(get("/api/awards").param("org", "강원특별자치도교육청").param("limit", "10").with(as(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[*].bidNtceNo", containsInAnyOrder("R26BK00000002", "R26BK00000003")))
                .andExpect(jsonPath("$[?(@.bidNtceNo == 'R26BK00000002')].organization").value(contains("강원특별자치도교육청")))
                .andExpect(jsonPath("$[0].winner").value("(주)가나"))
                .andExpect(jsonPath("$[0].amount").isNumber())
                .andExpect(jsonPath("$[0].rate").isNumber())
                .andExpect(jsonPath("$[0].bidders").value(5))
                .andExpect(jsonPath("$[0].openedAt").value("2026-12-10T02:00:00Z"))
                .andExpect(jsonPath("$[0].title").value("AI 교육 운영 용역"));

        mvc.perform(get("/api/awards").param("winner", "마바").with(as(member)))
                .andExpect(jsonPath("$", hasSize(1)));
        mvc.perform(get("/api/awards").param("limit", "0").with(as(member))).andExpect(status().isBadRequest());

        mvc.perform(get("/api/awards/stats").param("org", "강원특별자치도교육청").with(as(member)))
                .andExpect(jsonPath("$.count").value(2))
                .andExpect(jsonPath("$.avgRate").value(closeTo(89.5, 0.001)))
                .andExpect(jsonPath("$.topWinners[0].winner").value("(주)가나"))
                .andExpect(jsonPath("$.topWinners[0].count").value(2))
                .andExpect(jsonPath("$.topWinners[0].amount").value(140000000));
        mvc.perform(get("/api/awards/stats").with(as(member)))
                .andExpect(jsonPath("$.count").value(3))
                .andExpect(jsonPath("$.topWinners", hasSize(2)));

        mvc.perform(get("/api/notices/" + id).with(as(member)))
                .andExpect(jsonPath("$.awards", hasSize(1)))
                .andExpect(jsonPath("$.awards[0].winner").value("(주)가나"))
                .andExpect(jsonPath("$.awards[0].noticeId").value(id));
    }

    @Test
    void 로그인_안_하면_낙찰도_막힌다() throws Exception {
        mvc.perform(get("/api/awards")).andExpect(status().isUnauthorized());
    }

    @Test
    void 사전규격과_본공고를_잇고_목록에서_숨길_수_있다() throws Exception {
        // 길 1: 본공고 raw.bfSpecRgstNo
        long pre1 = put(Source.G2B_PRESPEC, "R26BD00000001", "학습 플랫폼 구축", "강원특별자치도교육청", null, null,
                "{\"bfSpecRgstNo\":\"R26BD00000001\",\"bidNtceNoList\":\"\"}");
        long bid1 = put(Source.G2B, "R26BK00000010", "학습 플랫폼 구축", "강원특별자치도교육청", null, null,
                "{\"bidNtceNo\":\"R26BK00000010\",\"bfSpecRgstNo\":\"R26BD00000001\"}");
        // 길 2: 사전규격 raw.bidNtceNoList (쉼표로 여러 개)
        long pre2 = put(Source.G2B_PRESPEC, "R26BD00000002", "홍보 영상 제작", "춘천시", null, null,
                "{\"bfSpecRgstNo\":\"R26BD00000002\",\"bidNtceNoList\":\"R26BK00000011,R26BK00000099\"}");
        long bid2 = put(Source.G2B, "R26BK00000011", "홍보 영상 제작", "춘천시", null, null, "{\"bidNtceNo\":\"R26BK00000011\",\"bfSpecRgstNo\":\"\"}");
        // 본공고 없는 사전규격
        long pre3 = put(Source.G2B_PRESPEC, "R26BD00000003", "행사 운영", "원주시", null, null, "{\"bfSpecRgstNo\":\"R26BD00000003\"}");

        mvc.perform(get("/api/notices/" + pre1).with(as(member)))
                .andExpect(jsonPath("$.bidNotices[*].id", contains((int) bid1)))
                .andExpect(jsonPath("$.prespecNotices", hasSize(0)));
        mvc.perform(get("/api/notices/" + bid1).with(as(member)))
                .andExpect(jsonPath("$.prespecNotices[*].id", contains((int) pre1)))
                .andExpect(jsonPath("$.prespecNotices[0].sourceLabel").value("나라장터 사전규격"));
        mvc.perform(get("/api/notices/" + bid2).with(as(member)))
                .andExpect(jsonPath("$.prespecNotices[*].id", contains((int) pre2)));

        mvc.perform(get("/api/notices").param("source", "G2B_PRESPEC").with(as(member)))
                .andExpect(jsonPath("$.total").value(3));
        mvc.perform(get("/api/notices").param("source", "G2B_PRESPEC").param("hideLinkedPrespec", "true").with(as(member)))
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].id").value((int) pre3));
    }

    @Test
    void 여러_출처_같은_공고를_묶고_대표만_보이게() throws Exception {
        Instant deadline = Instant.parse("2027-12-23T14:59:00Z");
        long biz = put(Source.BIZINFO, "PBLN_1", "2027년 창업중심대학 신규 주관기관 모집 공고", "중소벤처기업부", "창업진흥원", deadline, "{}");
        long ks = put(Source.KSTARTUP, "171419", "2027년 창업중심대학 신규 주관기관 모집공고", "중소벤처기업부", "공공기관", deadline, "{}");
        long other = put(Source.KSTARTUP, "171420", "2027년 청년 창업 사관학교 입교생 모집", "중소벤처기업진흥공단", "공공기관", deadline, "{}");

        var r = duplicates.rebuild();
        assertThat(r.groups()).isEqualTo(1);
        assertThat(r.notices()).isEqualTo(2);
        // 다시 해도 같다
        assertThat(duplicates.rebuild()).isEqualTo(r);

        mvc.perform(get("/api/notices/" + ks).with(as(member)))
                .andExpect(jsonPath("$.duplicates[*].id", contains((int) biz)))
                .andExpect(jsonPath("$.duplicates[0].sourceLabel").value("기업마당"));
        mvc.perform(get("/api/notices/" + other).with(as(member)))
                .andExpect(jsonPath("$.duplicates", hasSize(0)));

        // 창업 지원 공고라 우리 분야가 아님 → 전체 공고 보기로 센다(묶기만 보는 테스트)
        mvc.perform(get("/api/notices").param("relevantOnly", "false").with(as(member))).andExpect(jsonPath("$.total").value(3));
        // 정보가 같으면 출처 순서: 기업마당이 대표
        mvc.perform(get("/api/notices").param("collapseDuplicates", "true").param("relevantOnly", "false").with(as(member)))
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items[*].id", containsInAnyOrder((int) biz, (int) other)));
    }

    @Test
    void 상세에_첨부파일() throws Exception {
        long id = put(Source.G2B, "R26BK00000020", "AI 교육 운영", "강원특별자치도교육청", null, null, """
                {"bidNtceNo":"R26BK00000020","ntceSpecDocUrl1":"https://www.g2b.go.kr/f?fileSeq=1","ntceSpecFileNm1":"제안요청서.hwp",
                 "ntceSpecDocUrl2":"","ntceSpecFileNm2":""}""");
        mvc.perform(get("/api/notices/" + id).with(as(member)))
                .andExpect(jsonPath("$.attachments", hasSize(1)))
                .andExpect(jsonPath("$.attachments[0].name").value("제안요청서.hwp"))
                .andExpect(jsonPath("$.attachments[0].ext").value("hwp"))
                .andExpect(jsonPath("$.attachments[0].url").value("https://www.g2b.go.kr/f?fileSeq=1"));
    }

    @Test
    void 출처_고르기에_낙찰은_안_나온다() throws Exception {
        mvc.perform(get("/api/notices/facets").with(as(member)))
                .andExpect(jsonPath("$.sources[*].value", not(hasItem("G2B_AWARD"))));
    }
}
