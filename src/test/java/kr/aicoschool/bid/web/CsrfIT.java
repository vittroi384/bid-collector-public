package kr.aicoschool.bid.web;

import jakarta.servlet.http.Cookie;
import kr.aicoschool.bid.user.AppUser;
import org.junit.jupiter.api.Test;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 화면 JS 와 같은 방식(서버가 준 쿠키 XSRF-TOKEN → 머리 X-XSRF-TOKEN)으로만 바꾸기 요청이 통한다.
 *
 * 새 Spring 문맥에서 돈다: 다른 테스트의 csrf() 후처리기가 공유 CsrfFilter 의 토큰 저장소를 테스트용으로 바꿔 끼워
 * 같은 문맥을 쓰면 실제 쿠키 동작을 볼 수 없다(돌리는 순서에 따라 결과가 흔들렸음).
 */
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class CsrfIT extends WebTestBase {

    @Test
    void 토큰_없이_바꾸기_요청은_403() throws Exception {
        AppUser u = newUser(AppUser.Role.MEMBER);
        long id = notice("AI 교육 운영", "가상시청", inDays(5));
        mvc.perform(post("/api/notices/" + id + "/deal").with(as(u))).andExpect(status().isForbidden());
    }

    @Test
    void 서버가_준_쿠키의_토큰을_머리에_실으면_통과() throws Exception {
        AppUser u = newUser(AppUser.Role.MEMBER);
        long id = notice("AI 교육 운영", "가상시청", inDays(5));

        MvcResult page = mvc.perform(get("/login.html")).andExpect(status().isOk()).andReturn();
        Cookie token = page.getResponse().getCookie("XSRF-TOKEN");
        assertThat(token).isNotNull();
        assertThat(token.isHttpOnly()).isFalse();   // JS 가 읽어야 한다

        mvc.perform(post("/api/notices/" + id + "/deal").with(as(u)).cookie(token).header("X-XSRF-TOKEN", token.getValue()))
                .andExpect(status().isOk());
        mvc.perform(post("/api/notices/" + id + "/deal").with(as(u)).cookie(token).header("X-XSRF-TOKEN", "wrong-token"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/notices/" + id + "/deal").with(as(u)).cookie(token))
                .andExpect(status().isForbidden());
    }
}
