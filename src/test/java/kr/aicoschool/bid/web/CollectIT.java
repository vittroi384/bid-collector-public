package kr.aicoschool.bid.web;

import kr.aicoschool.bid.user.AppUser;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CollectIT extends WebTestBase {

    /** 비동기 수집이 끝날 때까지(테스트 스레드에서) 기다린다 */
    private void waitUntilIdle(AppUser admin) throws Exception {
        long until = System.currentTimeMillis() + 5000;
        while (true) {
            String body = mvc.perform(get("/api/collect/status").with(as(admin))).andReturn().getResponse().getContentAsString();
            if (body.contains("\"running\":false")) {
                return;
            }
            if (System.currentTimeMillis() > until) {
                throw new AssertionError("수집이 5초 안에 끝나지 않음");
            }
            Thread.sleep(50);
        }
    }

    @Test
    void 지금_수집은_비동기로_돌고_도는_중이면_409() throws Exception {
        AppUser admin = newUser(AppUser.Role.ADMIN);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch started = new CountDownLatch(1);
        when(collectionService.collectAll()).thenAnswer(inv -> {
            started.countDown();
            release.await(10, TimeUnit.SECONDS);
            return true;
        });
        try {
            mvc.perform(post("/api/collect/run").with(as(admin)).with(csrf())).andExpect(status().isAccepted());
            started.await(5, TimeUnit.SECONDS);
            mvc.perform(post("/api/collect/run").with(as(admin)).with(csrf())).andExpect(status().isConflict());
            mvc.perform(get("/api/collect/status").with(as(admin))).andExpect(jsonPath("$.running").value(true));
        } finally {
            release.countDown();
        }
        waitUntilIdle(admin);
        verify(collectionService, times(1)).collectAll();
    }

    @Test
    void 정기_수집이_돌고_있어도_409() throws Exception {
        AppUser admin = newUser(AppUser.Role.ADMIN);
        jdbc.update("insert into collection_run (source, status, started_at) values ('G2B', 'RUNNING', now())");
        mvc.perform(post("/api/collect/run").with(as(admin)).with(csrf())).andExpect(status().isConflict());
        // 오래된 RUNNING(서버가 죽어 남은 것)은 막지 않는다
        jdbc.update("update collection_run set started_at = now() - interval '3 hours'");
        mvc.perform(post("/api/collect/run").with(as(admin)).with(csrf())).andExpect(status().isAccepted());
        jdbc.update("delete from collection_run");
        waitUntilIdle(admin);
    }

    @Test
    void 출처별_현황() throws Exception {
        AppUser u = newUser(AppUser.Role.MEMBER);
        jdbc.update("insert into collection_run (source, status, fetched, inserted, updated, started_at, finished_at) values ('G2B', 'SUCCESS', 10, 3, 1, now() - interval '1 hour', now() - interval '1 hour')");
        jdbc.update("insert into collection_run (source, status, message, started_at, finished_at) values ('G2B', 'FAILED', '시간 초과', now(), now())");
        mvc.perform(get("/api/collect/status").with(as(u)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sources[?(@.source=='G2B')].last.status").value("FAILED"))
                .andExpect(jsonPath("$.sources[?(@.source=='G2B')].last.message").value("시간 초과"))
                .andExpect(jsonPath("$.sources[?(@.source=='G2B')].lastSuccessAt").isNotEmpty())
                .andExpect(jsonPath("$.sources.length()").value(kr.aicoschool.bid.notice.Source.values().length));
    }
}
