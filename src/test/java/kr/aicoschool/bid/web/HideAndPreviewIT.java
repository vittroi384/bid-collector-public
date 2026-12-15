package kr.aicoschool.bid.web;

import kr.aicoschool.bid.user.AppUser;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class HideAndPreviewIT extends WebTestBase {

    @Test
    void 관련_없음으로_숨기면_다시_적용에도_숨긴_채고_풀면_키워드대로() throws Exception {
        AppUser u = newUser(AppUser.Role.MEMBER);
        long id = notice("초등 코딩 교육 운영 용역(숨김시험)", "가상시청", inDays(5));
        assertThat(jdbc.queryForObject("select excluded from notice where id = ?", Boolean.class, id)).isFalse();

        mvc.perform(post("/api/notices/" + id + "/hide").with(as(u)).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get("/api/notices/" + id).with(as(u)))
                .andExpect(jsonPath("$.excluded").value(true))
                .andExpect(jsonPath("$.excludedBy").value("숨김"))
                .andExpect(jsonPath("$.hidden.byName").value(u.getDisplayName()));
        mvc.perform(post("/api/keywords/reapply").with(as(u)).with(csrf())).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select excluded_by from notice where id = ?", String.class, id)).isEqualTo("숨김");
        assertThat(jdbc.queryForObject("select count(*) from audit_log where user_id = ? and action = 'NOTICE_HIDE'", Integer.class, u.getId())).isEqualTo(1);

        mvc.perform(delete("/api/notices/" + id + "/hide").with(as(u)).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get("/api/notices/" + id).with(as(u)))
                .andExpect(jsonPath("$.excluded").value(false))
                .andExpect(jsonPath("$.hidden").doesNotExist());
        assertThat(jdbc.queryForObject("select cardinality(categories) > 0 from notice where id = ?", Boolean.class, id)).isTrue();
        mvc.perform(post("/api/notices/999999999/hide").with(as(u)).with(csrf())).andExpect(status().isNotFound());
    }

    @Test
    void 키워드_미리_보기는_새로_걸리는_공고만_센다() throws Exception {
        AppUser u = newUser(AppUser.Role.MEMBER);
        notice("미리보기시험 텃밭가꾸기 교육 운영", "가상시청", inDays(5));   // 교육운영 분야, 보이는 공고
        notice("미리보기시험 텃밭 울타리 공사", "가상시청", inDays(5));      // 분야 없음

        mvc.perform(get("/api/keywords/preview").with(as(u)).param("kind", "EXCLUDE").param("word", "미리보기시험"))
                .andExpect(jsonPath("$.affected").value(2))
                .andExpect(jsonPath("$.relevantAffected").value(1))
                .andExpect(jsonPath("$.examples.length()").value(2));
        mvc.perform(get("/api/keywords/preview").with(as(u)).param("kind", "CATEGORY").param("category", "교육운영").param("word", "미리보기시험"))
                .andExpect(jsonPath("$.affected").value(1))
                .andExpect(jsonPath("$.examples[0]").value("미리보기시험 텃밭 울타리 공사"));
        mvc.perform(get("/api/keywords/preview").with(as(u)).param("kind", "EXCLUDE").param("word", " "))
                .andExpect(status().isBadRequest());
    }
}
