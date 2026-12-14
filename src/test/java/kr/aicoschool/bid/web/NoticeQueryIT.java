package kr.aicoschool.bid.web;

import kr.aicoschool.bid.notice.Tags;
import kr.aicoschool.bid.user.AppUser;
import org.junit.jupiter.api.Test;

import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class NoticeQueryIT extends WebTestBase {

    @Test
    void 검색_필터_제외숨김_정렬_쪽나누기() throws Exception {
        AppUser u = newUser(AppUser.Role.MEMBER);
        long hard = notice("AI 교육 플랫폼 구축", "가상도청", inDays(2), Tags.HARD);
        long gangwon = notice("코딩 캠프 운영", "예시군 교육지원청", inDays(9), Tags.GANGWON_ONLY, Tags.SMALL_CONTRACT);
        long plain = notice("홍보 영상 제작", "가상시청", inDays(5));
        long closed = notice("지난 AI 교육", "가상시청", inDays(-3), Tags.GANGWON_ONLY);
        notice("본관 청소 용역", "가상시청", inDays(4));   // 제외 키워드

        // 기본: 제외 숨김, 마감순(지난 건 뒤로)
        mvc.perform(get("/api/notices").with(as(u)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(4))
                .andExpect(jsonPath("$.items[*].id", contains((int) hard, (int) plain, (int) gangwon, (int) closed)));
        mvc.perform(get("/api/notices").param("includeExcluded", "true").param("relevantOnly", "false").with(as(u)))   // 제외는 관련 공고가 아님
                .andExpect(jsonPath("$.total").value(5));
        mvc.perform(get("/api/notices").param("openOnly", "true").with(as(u)))
                .andExpect(jsonPath("$.total").value(3));

        // 추천: 강원제한+소액 → 일반 → 고난도 → 마감 지남
        mvc.perform(get("/api/notices").param("sort", "RECOMMEND").with(as(u)))
                .andExpect(jsonPath("$.items[*].id", contains((int) gangwon, (int) plain, (int) hard, (int) closed)))
                .andExpect(jsonPath("$.items[0].scoreReasons", hasItem("강원 지역 제한")));

        // 제목·기관 검색, 표시·분야 필터
        mvc.perform(get("/api/notices").param("q", "교육지원청").with(as(u)))
                .andExpect(jsonPath("$.items[*].id", contains((int) gangwon)));
        mvc.perform(get("/api/notices").param("q", "100%").with(as(u)))
                .andExpect(jsonPath("$.total").value(0));
        mvc.perform(get("/api/notices").param("tag", Tags.GANGWON_ONLY, Tags.SMALL_CONTRACT).with(as(u)))
                .andExpect(jsonPath("$.items[*].id", contains((int) gangwon)));
        mvc.perform(get("/api/notices").param("category", "영상제작").with(as(u)))
                .andExpect(jsonPath("$.items[*].id", contains((int) plain)));
        mvc.perform(get("/api/notices").param("source", "BIZINFO").with(as(u)))
                .andExpect(jsonPath("$.total").value(0));

        // 쪽 나누기
        mvc.perform(get("/api/notices").param("size", "2").param("page", "1").with(as(u)))
                .andExpect(jsonPath("$.total").value(4))
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[0].id").value(gangwon));
        mvc.perform(get("/api/notices").param("size", "500").with(as(u))).andExpect(status().isBadRequest());

        // 딜 있는 것만·내 것만
        mvc.perform(post("/api/notices/" + plain + "/deal").with(as(u)).with(csrf())).andExpect(status().isOk());
        mvc.perform(get("/api/notices").param("hasDeal", "true").with(as(u)))
                .andExpect(jsonPath("$.items[*].id", contains((int) plain)))
                .andExpect(jsonPath("$.items[0].deal.statusLabel").value("관심"));
        mvc.perform(get("/api/notices").param("mine", "true").with(as(newUser(AppUser.Role.MEMBER))))
                .andExpect(jsonPath("$.total").value(0));
    }

    @Test
    void 취소_공고는_기본으로_숨기고_보기를_켜면_보인다() throws Exception {
        AppUser u = newUser(AppUser.Role.MEMBER);
        notice("AI 교육 운영", "가상시청", inDays(5));
        notice("AI 교육 운영(취소)", "가상시청", inDays(5), Tags.CANCELED);
        mvc.perform(get("/api/notices").with(as(u))).andExpect(jsonPath("$.total").value(1));
        mvc.perform(get("/api/notices").param("includeCanceled", "true").with(as(u)))
                .andExpect(jsonPath("$.total").value(2));
        mvc.perform(get("/api/stats").with(as(u))).andExpect(jsonPath("$.openNotices").value(1));
    }

    @Test
    void 마감_기간으로_거르기() throws Exception {
        AppUser u = newUser(AppUser.Role.MEMBER);
        notice("AI 교육 하나", "가상시청", java.time.Instant.parse("2027-01-10T03:00:00Z"));
        notice("AI 교육 둘", "가상시청", java.time.Instant.parse("2027-01-20T03:00:00Z"));
        mvc.perform(get("/api/notices").param("deadlineFrom", "2027-01-10").param("deadlineTo", "2027-01-10").with(as(u)))
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].title").value("AI 교육 하나"));
    }

    @Test
    void 자세히는_원본과_딜을_같이() throws Exception {
        AppUser u = newUser(AppUser.Role.MEMBER);
        long id = notice("AI 교육", "가상시청", inDays(5), Tags.GANGWON_ONLY);
        mvc.perform(get("/api/notices/" + id).with(as(u)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.raw", startsWith("{\"k\":")))
                .andExpect(jsonPath("$.deal").doesNotExist())
                .andExpect(jsonPath("$.categories", contains("AI교육")));
        mvc.perform(get("/api/notices/999999").with(as(u))).andExpect(status().isNotFound());
        mvc.perform(get("/api/notices/facets").with(as(u)))
                .andExpect(jsonPath("$.tags", hasItems(Tags.GANGWON_ONLY, Tags.SMALL_CONTRACT, Tags.SW_BIZ, Tags.PRESPEC)))
                .andExpect(jsonPath("$.categories", hasItem("AI교육")));
    }
}
