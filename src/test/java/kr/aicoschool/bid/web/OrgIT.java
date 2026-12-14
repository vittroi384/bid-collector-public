package kr.aicoschool.bid.web;

import kr.aicoschool.bid.user.AppUser;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class OrgIT extends WebTestBase {

    private long deal(AppUser u, long noticeId) throws Exception {
        String json = mvc.perform(post("/api/notices/" + noticeId + "/deal").with(as(u)).with(csrf()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return Long.parseLong(json.replaceAll("^\\{\"id\":(\\d+).*", "$1"));
    }

    private void move(AppUser u, long dealId, String... to) throws Exception {
        for (String s : to) {
            mvc.perform(post("/api/deals/" + dealId + "/status").with(as(u)).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"" + s + "\"}")).andExpect(status().isOk());
        }
    }

    @Test
    void 기관이_낸_공고와_우리_영업_이력_수주율() throws Exception {
        AppUser u = newUser(AppUser.Role.MEMBER);
        long a = notice("AI 코딩 캠프 운영", "가상시청", inDays(5));
        long b = notice("홍보 영상 제작", "가상시청", inDays(-30));
        long c = notice("디지털 교육 운영", "가상시청", inDays(-60));
        notice("다른 기관 공고 운영", "예시군청", inDays(5));
        notice("가상시청 취소된 교육 운영", "가상시청", inDays(5), "취소");   // 취소는 안 셈

        deal(u, a);
        move(u, deal(u, b), "REVIEW", "SUBMITTED", "WON");
        move(u, deal(u, c), "REVIEW", "SUBMITTED", "LOST");

        mvc.perform(get("/api/orgs").param("name", "가상시청").with(as(u)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("가상시청"))
                .andExpect(jsonPath("$.notices").value(3))
                .andExpect(jsonPath("$.openNotices").value(1))
                .andExpect(jsonPath("$.byYear[0].count").value(3))
                .andExpect(jsonPath("$.recent", hasSize(3)))
                .andExpect(jsonPath("$.deals", hasSize(3)))
                .andExpect(jsonPath("$.won").value(1))
                .andExpect(jsonPath("$.lost").value(1))
                .andExpect(jsonPath("$.activeDeals").value(1))
                .andExpect(jsonPath("$.winRate").value(0.5));

        mvc.perform(get("/api/orgs").param("name", "없는 기관").with(as(u)))
                .andExpect(jsonPath("$.notices").value(0))
                .andExpect(jsonPath("$.winRate").doesNotExist());
        mvc.perform(get("/api/orgs").param("name", " ").with(as(u))).andExpect(status().isBadRequest());
    }
}
