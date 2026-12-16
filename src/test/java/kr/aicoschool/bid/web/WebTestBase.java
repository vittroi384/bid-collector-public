package kr.aicoschool.bid.web;

import kr.aicoschool.bid.TestcontainersConfiguration;
import kr.aicoschool.bid.ai.AiModel;
import kr.aicoschool.bid.collect.CollectionService;
import kr.aicoschool.bid.collect.IngestService;
import kr.aicoschool.bid.notice.NoticeDraft;
import kr.aicoschool.bid.notice.Source;
import kr.aicoschool.bid.user.AppUser;
import kr.aicoschool.bid.user.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;

/**
 * 화면 API 테스트의 공통 바탕. 모든 테스트 클래스가 같은 설정을 써서 Spring 문맥(과 DB 컨테이너)을 하나만 띄운다.
 * CollectionService 는 가짜로 바꿔 실제 출처를 부르지 않는다(정기 수집도 안 돎).
 * AiModel(Claude) 도 가짜: 기본은 키 없음(available = false). AI 테스트에서만 켠다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
abstract class WebTestBase {

    private static final AtomicInteger SEQ = new AtomicInteger();

    @Autowired protected MockMvc mvc;
    @Autowired protected UserService userService;
    @Autowired protected IngestService ingest;
    @Autowired protected JdbcTemplate jdbc;
    @MockitoBean protected CollectionService collectionService;
    @MockitoBean protected AiModel aiModel;

    @BeforeEach
    void cleanData() {
        jdbc.update("delete from notice");          // 딜·메모·기록은 cascade 로 같이 지워진다
        jdbc.update("delete from collection_run");
    }

    protected AppUser newUser(AppUser.Role role) {
        int n = SEQ.incrementAndGet();
        return userService.create("t-user-" + n, "password-" + n, "시험 " + n, role);
    }

    protected static RequestPostProcessor as(AppUser u) {
        return user(u.getUsername()).roles(u.getRole().name());
    }

    /** 공고 하나 넣고 id 를 돌려준다. 분류는 실제 키워드(V2)로 된다. */
    protected long notice(String title, String org, Instant deadline, String... tags) {
        String key = "T-" + SEQ.incrementAndGet();
        ingest.ingest(List.of(new NoticeDraft(Source.G2B, key, title, org, null, "용역", null,
                Instant.parse("2026-12-01T00:00:00Z"), deadline, "https://example.com/" + key, 1_000_000L, "{\"k\":\"" + key + "\"}", List.of(tags))));
        return jdbc.queryForObject("select id from notice where source_key = ?", Long.class, key);
    }

    protected static Instant inDays(long days) {
        return Instant.now().plus(Duration.ofDays(days));
    }
}
