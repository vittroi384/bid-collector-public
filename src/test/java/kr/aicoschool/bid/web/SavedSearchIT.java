package kr.aicoschool.bid.web;

import kr.aicoschool.bid.user.AppUser;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SavedSearchIT extends WebTestBase {

    private long save(AppUser u, String json) throws Exception {
        String res = mvc.perform(post("/api/saved-searches").with(as(u)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return Long.parseLong(res.replaceAll("^\\{\"id\":(\\d+).*", "$1"));
    }

    @Test
    void 저장하면_새_공고_0_에서_시작하고_뒤에_들어온_맞는_공고만_센다() throws Exception {
        AppUser u = newUser(AppUser.Role.MEMBER);
        notice("AI 코딩 캠프 운영", "가상시청", inDays(5), "강원제한");   // 저장 전에 있던 것
        long id = save(u, "{\"name\":\"강원 코딩\",\"filters\":{\"q\":\"코딩\",\"tag\":[\"강원제한\"],\"sort\":\"DEADLINE\"}}");

        Thread.sleep(5);   // 저장한 때보다 확실히 뒤에 모으게
        notice("AI 코딩 교실 운영", "가상군청", inDays(6), "강원제한");
        notice("코딩 교육 운영", "가상시청", inDays(6));                  // 강원제한 아님 → 안 셈
        notice("홍보 영상 제작", "가상시청", inDays(6), "강원제한");        // 검색어 안 맞음 → 안 셈
        notice("AI 코딩 캠프 지난 공고", "가상시청", inDays(-2), "강원제한");  // 마감 지남(기본은 마감 전만) → 안 셈

        mvc.perform(get("/api/saved-searches").with(as(u)))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].name").value("강원 코딩"))
                .andExpect(jsonPath("$[0].filters.q").value("코딩"))
                .andExpect(jsonPath("$[0].filters.tag[0]").value("강원제한"))
                .andExpect(jsonPath("$[0].newCount").value(1));

        mvc.perform(post("/api/saved-searches/" + id + "/open").with(as(u)).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.newCount").value(0));
    }

    @Test
    void 이름은_사람마다_겹치면_안_되고_남의_것은_못_지운다() throws Exception {
        AppUser u = newUser(AppUser.Role.MEMBER);
        AppUser other = newUser(AppUser.Role.MEMBER);
        long id = save(u, "{\"name\":\"내 담당\",\"filters\":{\"mine\":true}}");
        mvc.perform(post("/api/saved-searches").with(as(u)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"내 담당\",\"filters\":{}}"))
                .andExpect(status().isConflict());
        save(other, "{\"name\":\"내 담당\",\"filters\":{}}");   // 다른 사람은 같은 이름 가능
        mvc.perform(post("/api/saved-searches").with(as(u)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"   \",\"filters\":{}}"))
                .andExpect(status().isBadRequest());

        mvc.perform(get("/api/saved-searches").with(as(other))).andExpect(jsonPath("$", hasSize(1)));
        mvc.perform(delete("/api/saved-searches/" + id).with(as(other)).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(delete("/api/saved-searches/" + id).with(as(u)).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get("/api/saved-searches").with(as(u))).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void 내_담당_저장_검색은_내가_맡은_것만_센다() throws Exception {
        AppUser u = newUser(AppUser.Role.MEMBER);
        AppUser other = newUser(AppUser.Role.MEMBER);
        save(u, "{\"name\":\"내 것\",\"filters\":{\"mine\":true}}");
        Thread.sleep(5);
        long a = notice("AI 교육 운영", "가상시청", inDays(5));
        long b = notice("영상 제작 운영", "가상시청", inDays(5));
        mvc.perform(post("/api/notices/" + a + "/deal").with(as(u)).with(csrf())).andExpect(status().isOk());
        mvc.perform(post("/api/notices/" + b + "/deal").with(as(other)).with(csrf())).andExpect(status().isOk());
        mvc.perform(get("/api/saved-searches").with(as(u))).andExpect(jsonPath("$[0].newCount").value(1));
    }
}
