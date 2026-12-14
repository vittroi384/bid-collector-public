package kr.aicoschool.bid.web;

import kr.aicoschool.bid.user.AppUser;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuditIT extends WebTestBase {

    private List<Map<String, Object>> logs(AppUser u) {
        return jdbc.queryForList("select action, target, detail from audit_log where user_id = ? order by id", u.getId());
    }

    @Test
    void 딜_단계_메모_수정이_기록되고_실패한_요청은_안_남는다() throws Exception {
        AppUser u = newUser(AppUser.Role.MEMBER);
        long n = notice("AI 코딩 캠프 운영", "가상시청", inDays(5));
        String json = mvc.perform(post("/api/notices/" + n + "/deal").with(as(u)).with(csrf()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        long dealId = Long.parseLong(json.replaceAll("^\\{\"id\":(\\d+).*", "$1"));
        mvc.perform(post("/api/deals/" + dealId + "/status").with(as(u)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"REVIEW\"}")).andExpect(status().isOk());
        mvc.perform(post("/api/deals/" + dealId + "/status").with(as(u)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"WON\"}")).andExpect(status().isConflict());   // 실패 → 기록 없음
        mvc.perform(post("/api/deals/" + dealId + "/notes").with(as(u)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"body\":\"과업지시서 확인했어요\"}")).andExpect(status().isOk());
        mvc.perform(put("/api/deals/" + dealId).with(as(u)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"assigneeId\":" + u.getId() + ",\"bidAmount\":12000000}")).andExpect(status().isOk());

        var l = logs(u);
        assertThat(l).extracting(m -> m.get("action")).containsExactly("DEAL_CREATE", "DEAL_STATUS", "NOTE_ADD", "DEAL_EDIT");
        assertThat(l).allSatisfy(m -> assertThat(m.get("target")).isEqualTo("AI 코딩 캠프 운영"));
        assertThat(l.get(1).get("detail")).isEqualTo("관심 → 검토중");
        assertThat(l.get(2).get("detail")).isEqualTo("과업지시서 확인했어요");
        assertThat((String) l.get(3).get("detail")).contains("12,000,000원").contains("우리 마감 없음");
    }

    @Test
    void 키워드와_사용자_관리_기록에_비밀번호는_남지_않는다() throws Exception {
        AppUser admin = newUser(AppUser.Role.ADMIN);
        String json = mvc.perform(post("/api/keywords").with(as(admin)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"kind\":\"EXCLUDE\",\"word\":\"감사시험어\"}")).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long kw = Long.parseLong(json.replaceAll("^\\{\"id\":(\\d+).*", "$1"));
        mvc.perform(delete("/api/keywords/" + kw).with(as(admin)).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(post("/api/keywords/reapply").with(as(admin)).with(csrf())).andExpect(status().isOk());
        String created = mvc.perform(post("/api/users").with(as(admin)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"audit-new-1\",\"password\":\"secret-pass-777\",\"displayName\":\"감사 대상\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long uid = Long.parseLong(created.replaceAll("^\\{\"id\":(\\d+).*", "$1"));
        mvc.perform(patch("/api/users/" + uid).with(as(admin)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"active\":false,\"password\":\"another-pass-888\"}")).andExpect(status().isOk());

        var l = logs(admin);
        assertThat(l).extracting(m -> m.get("action"))
                .containsExactly("KEYWORD_ADD", "KEYWORD_DELETE", "KEYWORD_REAPPLY", "USER_CREATE", "USER_UPDATE");
        assertThat(l.get(0).get("target")).isEqualTo("감사시험어");
        assertThat(l.get(1).get("target")).isEqualTo("감사시험어");
        assertThat(l.get(3).get("target")).isEqualTo("감사 대상 (audit-new-1)");
        assertThat(l.get(4).get("detail")).isEqualTo("계정 끔 · 비밀번호 바꿈");
        String all = jdbc.queryForObject("select string_agg(coalesce(target,'') || coalesce(detail,''), '|') from audit_log", String.class);
        assertThat(all).doesNotContain("secret-pass-777").doesNotContain("another-pass-888");
    }

    @Test
    void 로그인_성공과_실패가_남는다() throws Exception {
        AppUser u = userService.create("audit-login", "right-password", "로그인 기록", AppUser.Role.MEMBER);
        mvc.perform(post("/login").with(csrf()).param("username", "audit-login").param("password", "right-password"))
                .andExpect(status().isNoContent());
        mvc.perform(post("/login").with(csrf()).param("username", "audit-login").param("password", "wrong-password"))
                .andExpect(status().isUnauthorized());
        assertThat(logs(u)).extracting(m -> m.get("action")).containsExactly("LOGIN", "LOGIN_FAILED");
    }

    @Test
    void 활동_기록_화면은_관리자만_거르기와_함께() throws Exception {
        AppUser admin = newUser(AppUser.Role.ADMIN);
        AppUser member = newUser(AppUser.Role.MEMBER);
        long n = notice("AI 교육 운영", "가상시청", inDays(5));
        mvc.perform(post("/api/notices/" + n + "/deal").with(as(member)).with(csrf())).andExpect(status().isOk());

        mvc.perform(get("/api/audit").with(as(member))).andExpect(status().isForbidden());
        mvc.perform(get("/api/audit").param("userId", String.valueOf(member.getId())).with(as(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].action").value("DEAL_CREATE"))
                .andExpect(jsonPath("$.items[0].actionLabel").value("관심 등록"))
                .andExpect(jsonPath("$.items[0].displayName").value(member.getDisplayName()));
        mvc.perform(get("/api/audit").param("userId", String.valueOf(member.getId())).param("action", "LOGIN").with(as(admin)))
                .andExpect(jsonPath("$.items", hasSize(0)));
        mvc.perform(get("/api/audit").param("q", "AI 교육").param("userId", String.valueOf(member.getId())).with(as(admin)))
                .andExpect(jsonPath("$.total").value(1));
        mvc.perform(get("/api/audit/actions").with(as(admin))).andExpect(jsonPath("$[0].value").value("LOGIN"));
    }
}
