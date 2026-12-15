package kr.aicoschool.bid.web;

import kr.aicoschool.bid.user.AppUser;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ClientErrorIT extends WebTestBase {

    static final String FOLD = "Mozilla/5.0 (Linux; Android 14; SM-F946N) AppleWebKit/537.36 (KHTML, like Gecko) SamsungBrowser/26.0 Chrome/122.0.0.0 Mobile Safari/537.36";

    @Test
    void 화면_오류는_활동_기록에_기기와_함께_남고_한_시간에_20건까지() throws Exception {
        AppUser u = newUser(AppUser.Role.MEMBER);
        String body = """
                {"message":"TypeError: x is undefined","source":"https://bid.example.com/js/pages/detail.js?v=3","line":120,"col":7,
                 "stack":"at draw (detail.js:120:7)","page":"#/notice/7","viewport":"344×882","agent":"%s"}""".formatted(FOLD);
        mvc.perform(post("/api/client-errors").with(as(u)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNoContent());
        Map<String, Object> row = jdbc.queryForMap("select action, target, detail from audit_log where user_id = ? order by id desc limit 1", u.getId());
        assertThat(row.get("action")).isEqualTo("CLIENT_ERROR");
        assertThat((String) row.get("target")).isEqualTo("#/notice/7 · 344×882 · Android 14; SM-F946N · 삼성 인터넷 26");
        assertThat((String) row.get("detail")).startsWith("TypeError: x is undefined @ detail.js:120:7\nat draw");

        for (int i = 0; i < 25; i++) {
            mvc.perform(post("/api/client-errors").with(as(u)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isNoContent());
        }
        assertThat(jdbc.queryForObject("select count(*) from audit_log where user_id = ? and action = 'CLIENT_ERROR'", Integer.class, u.getId()))
                .isEqualTo(20);
    }
}
