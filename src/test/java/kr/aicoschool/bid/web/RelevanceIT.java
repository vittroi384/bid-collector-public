package kr.aicoschool.bid.web;

import kr.aicoschool.bid.notice.Tags;
import kr.aicoschool.bid.user.AppUser;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** "우리 회사 관련 공고"(notice.Relevance)가 목록·머리 요약·엑셀·저장 검색·일정 달력에서 같은 뜻인지 (진짜 PostgreSQL). */
class RelevanceIT extends WebTestBase {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    /** 곧 마감(2시간 뒤) 공고 다섯: 관련 둘(분야·강원 표시), 관련 아님 셋(소액수의만·아무것도 없음·제외 키워드). */
    private long[] fiveNotices() {
        Instant soon = Instant.now().plus(Duration.ofHours(2));
        return new long[]{
                notice("AI 교육 운영 용역", "가상시청", soon),                                  // 분야
                notice("사무용 가구 구매", "가상도청", soon, Tags.GANGWON),                       // 강원 표시
                notice("사무용 의자 구매", "가상시청", soon, Tags.SMALL_CONTRACT),                // 소액수의만: 관련 아님
                notice("복사 용지 구매", "가상시청", soon),                                       // 아무것도 없음
                notice("본관 청소 용역", "가상군청", soon, Tags.GANGWON_ONLY)};                   // 제외 키워드: 강원제한이어도 관련 아님
    }

    @Test
    void 목록은_기본이_관련_공고만이고_끄면_전체() throws Exception {
        AppUser u = newUser(AppUser.Role.MEMBER);
        long[] n = fiveNotices();
        mvc.perform(get("/api/notices").with(as(u)))
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.relevantTotal").value(2))
                .andExpect(jsonPath("$.allTotal").value(4))
                .andExpect(jsonPath("$.items[*].id", containsInAnyOrder((int) n[0], (int) n[1])));
        mvc.perform(get("/api/notices").param("relevantOnly", "false").with(as(u)))
                .andExpect(jsonPath("$.total").value(4))
                .andExpect(jsonPath("$.relevantTotal").value(2))
                .andExpect(jsonPath("$.allTotal").value(4));
        // 제외 포함을 켜도 관련 공고에는 제외가 안 들어온다. 전체로 보면 들어온다
        mvc.perform(get("/api/notices").param("includeExcluded", "true").with(as(u)))
                .andExpect(jsonPath("$.total").value(2));
        mvc.perform(get("/api/notices").param("includeExcluded", "true").param("relevantOnly", "false").with(as(u)))
                .andExpect(jsonPath("$.total").value(5));
        // 다른 조건과 같이: 소액수의 칩은 관련 공고 안에서 거른다
        mvc.perform(get("/api/notices").param("tag", Tags.SMALL_CONTRACT).with(as(u)))
                .andExpect(jsonPath("$.total").value(0))
                .andExpect(jsonPath("$.allTotal").value(1));
    }

    @Test
    void 머리_요약은_관련_공고로_센다() throws Exception {
        AppUser u = newUser(AppUser.Role.MEMBER);
        fiveNotices();
        mvc.perform(get("/api/stats/today").with(as(u)))
                .andExpect(jsonPath("$.dueSoon").value(2))    // 소액수의만 붙은 공고는 이제 안 센다
                .andExpect(jsonPath("$.newSince").value(2));
    }

    @Test
    void 엑셀은_화면과_같은_기본값() throws Exception {
        AppUser u = newUser(AppUser.Role.MEMBER);
        fiveNotices();
        mvc.perform(get("/api/export/notices.xlsx").with(as(u)))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Total-Count", "2"));
        mvc.perform(get("/api/export/notices.xlsx").param("relevantOnly", "false").with(as(u)))
                .andExpect(header().string("X-Total-Count", "4"));
    }

    @Test
    void 저장_검색은_전체_보기를_기억하고_새_공고도_그_기준으로() throws Exception {
        AppUser u = newUser(AppUser.Role.MEMBER);
        for (String body : new String[]{"{\"name\":\"관련\",\"filters\":{}}", "{\"name\":\"전체\",\"filters\":{\"relevantOnly\":false}}"}) {
            mvc.perform(post("/api/saved-searches").with(as(u)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isCreated());
        }
        Thread.sleep(5);
        fiveNotices();
        mvc.perform(get("/api/saved-searches").with(as(u)))
                .andExpect(jsonPath("$[0].filters.relevantOnly").doesNotExist())
                .andExpect(jsonPath("$[0].newCount").value(2))
                .andExpect(jsonPath("$[1].filters.relevantOnly").value(false))
                .andExpect(jsonPath("$[1].newCount").value(4));
    }

    @Test
    void 일정_달력의_다른_공고_마감도_관련_공고만() throws Exception {
        AppUser u = newUser(AppUser.Role.MEMBER);
        Instant at = Instant.now().plus(Duration.ofDays(3));
        notice("AI 교육 운영 용역", "가상시청", at);
        notice("사무용 가구 구매", "가상도청", at, Tags.GANGWON_EDU);
        notice("사무용 의자 구매", "가상시청", at, Tags.SMALL_CONTRACT);
        notice("복사 용지 구매", "가상시청", at);
        LocalDate day = LocalDate.ofInstant(at, KST);
        mvc.perform(get("/api/calendar").param("from", day.minusDays(1).toString()).param("to", day.plusDays(1).toString())
                        .param("all", "true").with(as(u)))
                .andExpect(jsonPath("$.events", hasSize(2)))
                .andExpect(jsonPath("$.otherDeadlines['" + day + "']").value(2));
    }
}
