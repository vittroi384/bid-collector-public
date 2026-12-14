package kr.aicoschool.bid.web;

import kr.aicoschool.bid.deal.DealService;
import kr.aicoschool.bid.deal.DealStatus;
import kr.aicoschool.bid.user.AppUser;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.hamcrest.Matchers.closeTo;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class StatsIT extends WebTestBase {

    @Autowired DealService deals;

    private void dealEndingIn(AppUser u, String title, DealStatus... path) {
        var d = deals.createForNotice(notice(title, "가상시청", inDays(5)), u);
        for (DealStatus s : path) {
            deals.changeStatus(d.id(), s, u);
        }
    }

    @Test
    void 수주율은_수주_나누기_수주더하기탈락_포기는_빼고() throws Exception {
        AppUser u = newUser(AppUser.Role.MEMBER);
        DealStatus[] toSubmit = {DealStatus.REVIEW, DealStatus.SUBMITTED};
        dealEndingIn(u, "AI 교육 하나", DealStatus.REVIEW, DealStatus.SUBMITTED, DealStatus.WON);
        dealEndingIn(u, "AI 교육 둘", DealStatus.REVIEW, DealStatus.SUBMITTED, DealStatus.WON);
        dealEndingIn(u, "영상 제작 셋", DealStatus.REVIEW, DealStatus.SUBMITTED, DealStatus.WON);
        dealEndingIn(u, "영상 제작 넷", DealStatus.REVIEW, DealStatus.SUBMITTED, DealStatus.LOST);
        dealEndingIn(u, "행사 운영 다섯", DealStatus.DROPPED);
        dealEndingIn(u, "행사 운영 여섯", toSubmit);
        dealEndingIn(u, "누리집 일곱");

        mvc.perform(get("/api/stats").with(as(u)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.winRate").value(closeTo(0.75, 1e-9)))
                .andExpect(jsonPath("$.won").value(3))
                .andExpect(jsonPath("$.lost").value(1))
                .andExpect(jsonPath("$.activeDeals").value(2))
                .andExpect(jsonPath("$.stages[0].status").value("INTEREST"))
                .andExpect(jsonPath("$.stages[0].count").value(1))
                .andExpect(jsonPath("$.stages[2].count").value(1))
                .andExpect(jsonPath("$.stages[5].count").value(1))
                .andExpect(jsonPath("$.categories[?(@.category=='AI교육')].won").value(2))
                .andExpect(jsonPath("$.months.length()").value(12))
                .andExpect(jsonPath("$.months[11].won").value(3))
                .andExpect(jsonPath("$.months[11].submitted").value(5));
    }

    @Test
    void 결과가_없으면_수주율은_비어_있다() throws Exception {
        AppUser u = newUser(AppUser.Role.MEMBER);
        mvc.perform(get("/api/stats").with(as(u)))
                .andExpect(jsonPath("$.winRate").doesNotExist())
                .andExpect(jsonPath("$.won").value(0));
    }

    @Test
    void 오늘_요약은_우리_분야만_센다() throws Exception {
        AppUser u = newUser(AppUser.Role.MEMBER);
        notice("AI 교육 운영 용역", "가상시청", java.time.Instant.now().plus(java.time.Duration.ofHours(2)));   // 분야 있음, 곧 마감
        notice("사무용 가구 구매", "가상시청", java.time.Instant.now().plus(java.time.Duration.ofHours(2)), "강원제한");   // 표시로 들어옴
        notice("사무용 가구 구매 둘", "가상시청", java.time.Instant.now().plus(java.time.Duration.ofHours(2)));   // 우리 분야 아님
        notice("AI 교육 다음 주", "가상시청", inDays(7));                                                  // 새 공고지만 마감은 멀다
        notice("AI 교육 취소", "가상시청", java.time.Instant.now().plus(java.time.Duration.ofHours(2)), "취소");
        mvc.perform(get("/api/stats/today").with(as(u)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dueSoon").value(2))
                .andExpect(jsonPath("$.newSince").value(3))
                .andExpect(jsonPath("$.activeDeals").value(0))
                .andExpect(jsonPath("$.winRate").doesNotExist());
    }
}
