package kr.aicoschool.bid.web;

import kr.aicoschool.bid.user.AppUser;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class AuthIT extends WebTestBase {

    @Test
    void 로그인_안_하면_API는_401() throws Exception {
        mvc.perform(get("/api/notices")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/stats")).andExpect(status().isUnauthorized());
    }

    @Test
    void 로그인_안_하면_화면은_로그인_페이지로() throws Exception {
        mvc.perform(get("/")).andExpect(status().is3xxRedirection())
                .andExpect(header().string("Location", containsString("/login.html")));
    }

    @Test
    void 로그인_화면과_상태확인은_열려_있다() throws Exception {
        mvc.perform(get("/login.html")).andExpect(status().isOk());
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }

    @Test
    void 맞는_비밀번호면_204_틀리면_401() throws Exception {
        AppUser u = userService.create("login-ok", "right-password", "로그인 시험", AppUser.Role.MEMBER);
        mvc.perform(post("/login").with(csrf()).param("username", u.getUsername()).param("password", "right-password"))
                .andExpect(status().isNoContent());
        mvc.perform(post("/login").with(csrf()).param("username", u.getUsername()).param("password", "wrong-password"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("아이디나 비밀번호가 맞지 않아요"));
    }

    @Test
    void 꺼진_계정은_로그인_못_한다() throws Exception {
        AppUser admin = newUser(AppUser.Role.ADMIN);
        AppUser u = userService.create("login-off", "right-password", "끈 계정", AppUser.Role.MEMBER);
        userService.update(u.getId(), false, null, null, null, admin);
        mvc.perform(post("/login").with(csrf()).param("username", "login-off").param("password", "right-password"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message", containsString("멈춘 계정")));
    }

    @Test
    void 사용자_관리는_관리자만() throws Exception {
        AppUser member = newUser(AppUser.Role.MEMBER);
        AppUser admin = newUser(AppUser.Role.ADMIN);
        String body = "{\"username\":\"new-member-1\",\"password\":\"password-1234\",\"displayName\":\"새 사람\"}";

        mvc.perform(get("/api/users").with(as(member))).andExpect(status().isOk());  // 담당자 고르기용 목록은 누구나
        mvc.perform(post("/api/users").with(as(member)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mvc.perform(patch("/api/users/" + admin.getId()).with(as(member)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"active\":false}"))
                .andExpect(status().isForbidden());

        mvc.perform(post("/api/users").with(as(admin)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("MEMBER"))
                .andExpect(jsonPath("$.active").value(true));
        mvc.perform(post("/api/users").with(as(admin)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict());
    }

    @Test
    void 관리자는_자기_계정을_끄지_못한다() throws Exception {
        AppUser admin = newUser(AppUser.Role.ADMIN);
        mvc.perform(patch("/api/users/" + admin.getId()).with(as(admin)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"active\":false}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void 지금_수집은_관리자만() throws Exception {
        AppUser member = newUser(AppUser.Role.MEMBER);
        mvc.perform(post("/api/collect/run").with(as(member)).with(csrf())).andExpect(status().isForbidden());
    }

    @Test
    void 내_정보() throws Exception {
        AppUser member = newUser(AppUser.Role.MEMBER);
        mvc.perform(get("/api/me").with(as(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value(member.getUsername()))
                .andExpect(jsonPath("$.role").value("MEMBER"));
    }
}
