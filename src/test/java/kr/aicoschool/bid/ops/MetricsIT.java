package kr.aicoschool.bid.ops;

import kr.aicoschool.bid.TestcontainersConfiguration;
import kr.aicoschool.bid.collect.CollectionService;
import kr.aicoschool.bid.user.AppUser;
import kr.aicoschool.bid.user.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.sql.Timestamp;
import java.time.Instant;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** /actuator/prometheus: 지표 이름·값과 누가 볼 수 있는지. 지표 내보내기를 켠 문맥이라 따로 띄운다. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
@AutoConfigureMetrics
@TestPropertySource(properties = "bid.metrics.token=test-scrape-token")
class MetricsIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserService users;
    @Autowired CollectMetrics metrics;
    @MockitoBean CollectionService collectionService;

    private static RequestPostProcessor from(String ip) {
        return req -> {
            req.setRemoteAddr(ip);
            return req;
        };
    }

    @Test
    void 수집_지표와_보는_사람_제한() throws Exception {
        Instant t = Instant.now().minusSeconds(3600);
        jdbc.update("insert into collection_run (source, status, fetched, inserted, started_at, finished_at) values ('G2B', 'SUCCESS', 120, 15, ?, ?)",
                Timestamp.from(t), Timestamp.from(t.plusSeconds(42)));
        jdbc.update("insert into collection_run (source, status, message, started_at, finished_at) values ('KSTARTUP', 'FAILED', 'K-Startup 오류 22: 한도 초과', ?, ?)",
                Timestamp.from(t), Timestamp.from(t.plusSeconds(3)));

        // 띄울 때 읽어 둔 값(15초 재사용)을 버리고, 새 오류 코드 지표가 먼저 만들어지게 한 번 읽는다
        // (처음 보이는 오류 코드 지표는 만들어진 다음 긁기부터 나온다)
        metrics.forget();
        metrics.snapshot();

        // 이 컴퓨터 안에서 바로(MockMvc 기본 주소 127.0.0.1)
        mvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("bid_collect_runs_total{application=\"bid-collector\",source=\"KSTARTUP\",status=\"FAILED\"} 1.0")))
                .andExpect(content().string(containsString("bid_collect_fetched_total{application=\"bid-collector\",source=\"G2B\"} 120.0")))
                .andExpect(content().string(containsString("bid_collect_duration_seconds_sum{application=\"bid-collector\",source=\"G2B\"} 42.0")))
                .andExpect(content().string(containsString("bid_collect_api_errors_total{application=\"bid-collector\",code=\"22\",source=\"KSTARTUP\"} 1.0")))
                .andExpect(content().string(containsString("bid_collect_last_failed{application=\"bid-collector\",source=\"KSTARTUP\"} 1.0")))
                .andExpect(content().string(containsString("bid_ai_enabled{application=\"bid-collector\"} 0.0")))
                .andExpect(content().string(containsString("bid_ai_calls_total{application=\"bid-collector\",outcome=\"ok\",purpose=\"judge\"} 0.0")))
                .andExpect(content().string(containsString("bid_ai_month_budget_usd{application=\"bid-collector\"} 100.0")))
                .andExpect(content().string(containsString("bid_collect_last_success_age_seconds{application=\"bid-collector\",source=\"G2B\"}")))
                .andExpect(content().string(containsString("jvm_memory_used_bytes")));

        // 프록시를 거친 요청·바깥 주소는 막힘(로그인으로 보냄)
        mvc.perform(get("/actuator/prometheus").header("X-Forwarded-For", "203.0.113.5")).andExpect(status().is3xxRedirection());
        mvc.perform(get("/actuator/prometheus").with(from("203.0.113.5"))).andExpect(status().is3xxRedirection());
        mvc.perform(get("/actuator/prometheus").with(from("203.0.113.5")).header("Authorization", "Bearer wrong")).andExpect(status().is3xxRedirection());
        // 수집기 토큰·관리자는 됨, 영업팀은 안 됨
        mvc.perform(get("/actuator/prometheus").with(from("172.17.0.1")).header("Authorization", "Bearer test-scrape-token")).andExpect(status().isOk());
        AppUser admin = users.create("metrics-admin", "password-1234", "지표 관리자", AppUser.Role.ADMIN);
        AppUser member = users.create("metrics-member", "password-1234", "지표 영업", AppUser.Role.MEMBER);
        mvc.perform(get("/actuator/prometheus").with(from("203.0.113.5")).with(user(admin.getUsername()).roles("ADMIN"))).andExpect(status().isOk());
        mvc.perform(get("/actuator/prometheus").with(from("203.0.113.5")).with(user(member.getUsername()).roles("MEMBER"))).andExpect(status().isForbidden());
    }
}
