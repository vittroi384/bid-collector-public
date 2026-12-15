package kr.aicoschool.bid.web;

import jakarta.servlet.http.Cookie;
import kr.aicoschool.bid.user.AppUser;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 이 기기에서 로그인 유지: 세션 없이 쿠키만으로 들어가지고, 동시에 써도 안 끊기고, 로그아웃·비밀번호 바꾸기·끄기로 끊긴다. */
class DeviceLoginIT extends WebTestBase {

    @Autowired JdbcTemplate jdbc;

    private Cookie login(String username, boolean keep) throws Exception {
        var req = post("/login").with(csrf()).param("username", username).param("password", "right-password");
        if (keep) req.param("remember-me", "on");
        MvcResult r = mvc.perform(req).andExpect(status().isNoContent()).andReturn();
        return r.getResponse().getCookie("remember-me");
    }

    private int rows(String username) {
        return jdbc.queryForObject("select count(*) from persistent_logins where username = ?", Integer.class, username);
    }

    @Test
    void 켜면_쿠키만으로_들어가고_동시에_써도_안_끊긴다() throws Exception {
        userService.create("keep-1", "right-password", "유지 시험", AppUser.Role.MEMBER);
        assertThat(login("keep-1", false)).isNull();
        Cookie c = login("keep-1", true);
        assertThat(c).isNotNull();
        assertThat(c.getMaxAge()).isGreaterThan(300 * 24 * 3600);
        assertThat(c.isHttpOnly()).isTrue();

        // 새 세션(쿠키만) 요청 여러 번 = 화면이 한꺼번에 보내는 요청들. 같은 쿠키로 계속 된다
        for (int i = 0; i < 3; i++) {
            mvc.perform(get("/api/me").cookie(c)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.username").value("keep-1"));
        }
        mvc.perform(get("/api/me").cookie(new Cookie("remember-me", "bm90OnJpZ2h0"))).andExpect(status().isUnauthorized());
    }

    @Test
    void 로그아웃은_이_기기만_끊는다() throws Exception {
        userService.create("keep-2", "right-password", "유지 시험", AppUser.Role.MEMBER);
        Cookie phone = login("keep-2", true);
        Cookie pc = login("keep-2", true);
        assertThat(rows("keep-2")).isEqualTo(2);

        mvc.perform(post("/logout").with(csrf()).cookie(pc)).andExpect(status().isNoContent());
        mvc.perform(get("/api/me").cookie(pc)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/me").cookie(phone)).andExpect(status().isOk());
    }

    @Test
    void 비밀번호를_바꾸거나_끄면_유지된_로그인이_끊긴다() throws Exception {
        AppUser admin = newUser(AppUser.Role.ADMIN);
        AppUser a = userService.create("keep-3", "right-password", "유지 시험", AppUser.Role.MEMBER);
        Cookie c = login("keep-3", true);
        userService.update(a.getId(), null, null, null, "new-password-1", admin);
        mvc.perform(get("/api/me").cookie(c)).andExpect(status().isUnauthorized());

        AppUser b = userService.create("keep-4", "right-password", "유지 시험", AppUser.Role.MEMBER);
        Cookie d = login("keep-4", true);
        userService.update(b.getId(), false, null, null, null, admin);
        mvc.perform(get("/api/me").cookie(d)).andExpect(status().isUnauthorized());
        assertThat(rows("keep-4")).isZero();
    }
}
