package kr.aicoschool.bid.web;

import kr.aicoschool.bid.user.AppUser;
import org.junit.jupiter.api.Test;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CollectAlertIT extends WebTestBase {

    private void run(String source, String status, Duration ago, String message) {
        Instant t = Instant.now().minus(ago);
        jdbc.update("insert into collection_run (source, status, fetched, message, started_at, finished_at) values (?, ?, 0, ?, ?, ?)",
                source, status, message, Timestamp.from(t), Timestamp.from(t.plusSeconds(30)));
    }

    @Test
    void 마지막_수집_실패와_24시간_넘은_성공만_경고하고_꺼둔_출처는_빼기() throws Exception {
        AppUser admin = newUser(AppUser.Role.ADMIN);
        run("G2B", "SUCCESS", Duration.ofHours(3), null);              // 괜찮음
        run("BIZINFO", "SUCCESS", Duration.ofHours(30).plusMinutes(10), null);   // 30시간 전 성공이 마지막
        run("KSTARTUP", "SUCCESS", Duration.ofHours(8), null);
        run("KSTARTUP", "FAILED", Duration.ofHours(2), "K-Startup 오류 22: 한도 초과");   // 마지막이 실패
        run("GOV24", "SKIPPED", Duration.ofHours(1), "인증키 없음");     // 키 없어 꺼 둔 것

        mvc.perform(get("/api/ops/collect-alerts").with(as(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.alerts", hasSize(2)))
                .andExpect(jsonPath("$.alerts[0].source").value("BIZINFO"))
                .andExpect(jsonPath("$.alerts[0].reason").value("30시간째 성공한 수집이 없어요"))
                .andExpect(jsonPath("$.alerts[1].source").value("KSTARTUP"))
                .andExpect(jsonPath("$.alerts[1].reason").value("마지막 수집 실패"))
                .andExpect(jsonPath("$.alerts[1].message").value("K-Startup 오류 22: 한도 초과"));

        mvc.perform(get("/api/ops/collect-alerts").with(as(newUser(AppUser.Role.MEMBER)))).andExpect(status().isForbidden());
    }

    @Test
    void 서버_감시_통과는_관리자만() throws Exception {
        mvc.perform(get("/ops/grafana-auth").with(as(newUser(AppUser.Role.ADMIN)))).andExpect(status().isNoContent());
        mvc.perform(get("/ops/grafana-auth").with(as(newUser(AppUser.Role.MEMBER)))).andExpect(status().isForbidden());
        mvc.perform(get("/ops/grafana-auth")).andExpect(status().is3xxRedirection());
    }
}
