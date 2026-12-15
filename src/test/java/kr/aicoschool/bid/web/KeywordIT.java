package kr.aicoschool.bid.web;

import kr.aicoschool.bid.user.AppUser;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class KeywordIT extends WebTestBase {

    private long add(AppUser u, String json) throws Exception {
        String res = mvc.perform(post("/api/keywords").with(as(u)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return Long.parseLong(res.replaceAll("^\\{\"id\":(\\d+).*", "$1"));
    }

    @Test
    void 더하고_겹치면_409_지우고_다시_적용() throws Exception {
        AppUser u = newUser(AppUser.Role.MEMBER);
        long shelf = notice("도서관 서가 정리 용역", "가상시청", inDays(5));
        long drone = notice("드론 촬영 체험", "가상시청", inDays(5));

        long ex = add(u, "{\"kind\":\"EXCLUDE\",\"word\":\"서가\"}");
        long cat = add(u, "{\"kind\":\"CATEGORY\",\"category\":\"드론\",\"word\":\"드론\"}");
        try {
            mvc.perform(post("/api/keywords").with(as(u)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"kind\":\"EXCLUDE\",\"word\":\" 서가 \"}")).andExpect(status().isConflict());
            mvc.perform(post("/api/keywords").with(as(u)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"kind\":\"CATEGORY\",\"category\":\"드론\",\"word\":\"드 론\"}"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.message").value("띄어쓰기만 다른 \"드론\"가 이미 있어요. 띄어쓰기는 무시하고 찾아서 같은 키워드예요"));
            mvc.perform(post("/api/keywords").with(as(u)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"kind\":\"CATEGORY\",\"word\":\"분야 없음\"}")).andExpect(status().isBadRequest());
            mvc.perform(post("/api/keywords").with(as(u)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"kind\":\"EXCLUDE\",\"word\":\"\"}")).andExpect(status().isBadRequest());

            mvc.perform(post("/api/keywords/reapply").with(as(u)).with(csrf()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.changed").value(2));
            assertThat(jdbc.queryForObject("select excluded from notice where id = ?", Boolean.class, shelf)).isTrue();
            assertThat(jdbc.queryForObject("select '드론' = any(categories) from notice where id = ?", Boolean.class, drone)).isTrue();

            mvc.perform(post("/api/keywords/reapply").with(as(u)).with(csrf()))
                    .andExpect(jsonPath("$.changed").value(0));   // 두 번 눌러도 더 안 바뀜
        } finally {
            mvc.perform(delete("/api/keywords/" + ex).with(as(u)).with(csrf())).andExpect(status().isNoContent());
            mvc.perform(delete("/api/keywords/" + cat).with(as(u)).with(csrf())).andExpect(status().isNoContent());
        }
        mvc.perform(delete("/api/keywords/" + ex).with(as(u)).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(post("/api/keywords/reapply").with(as(u)).with(csrf())).andExpect(jsonPath("$.changed").value(2));
        assertThat(jdbc.queryForObject("select excluded from notice where id = ?", Boolean.class, shelf)).isFalse();
    }

    @Test
    void 목록에_첫_키워드가_보인다() throws Exception {
        AppUser u = newUser(AppUser.Role.MEMBER);
        mvc.perform(get("/api/keywords").with(as(u)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.word=='청소')].kind").value("EXCLUDE"));
    }
}
