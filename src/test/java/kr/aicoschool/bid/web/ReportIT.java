package kr.aicoschool.bid.web;

import kr.aicoschool.bid.user.AppUser;
import org.junit.jupiter.api.Test;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ReportIT extends WebTestBase {

    @Test
    void 일일_보고에_새_관련_공고와_마감_임박_영업이_들어간다() throws Exception {
        AppUser admin = newUser(AppUser.Role.ADMIN);
        long fresh = notice("학교 AI 코딩 캠프 운영 <특별>", "가상교육청", inDays(10), "강원제한");
        notice("청사 청소 용역", "가상시청", inDays(10));   // 관련 아님
        long soon = notice("홍보 영상 제작", "가상군청", inDays(2));
        mvc.perform(post("/api/notices/" + soon + "/deal").with(as(admin)).with(csrf())).andExpect(status().isOk());

        mvc.perform(get("/api/reports/daily/preview").with(as(admin)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/html"))
                .andExpect(content().string(containsString("학교 AI 코딩 캠프 운영 &lt;특별&gt;")))   // 제목은 이스케이프
                .andExpect(content().string(containsString("/#/notice/" + fresh)))
                .andExpect(content().string(containsString("3일 안에 마감되는 진행 중 영업")))
                .andExpect(content().string(containsString("홍보 영상 제작")))
                .andExpect(content().string(not(containsString("청사 청소"))));
    }

    @Test
    void 월간_보고와_보내기_설정_없음_관리자만() throws Exception {
        AppUser admin = newUser(AppUser.Role.ADMIN);
        AppUser member = newUser(AppUser.Role.MEMBER);
        mvc.perform(get("/api/reports/monthly/preview").with(as(admin)))
                .andExpect(status().isOk()).andExpect(content().string(containsString("월간 영업 보고")));
        mvc.perform(get("/api/reports/status").with(as(admin)))
                .andExpect(jsonPath("$.mailConfigured").value(false))
                .andExpect(jsonPath("$.recipients[0]").value("sales@example.com"));
        mvc.perform(post("/api/reports/daily/send").with(as(admin)).with(csrf()))
                .andExpect(status().isServiceUnavailable());
        mvc.perform(get("/api/reports/daily/preview").with(as(member))).andExpect(status().isForbidden());
        mvc.perform(get("/api/reports/weekly/preview").with(as(admin))).andExpect(status().isNotFound());
    }

    @Test
    void 키워드_추천() throws Exception {
        AppUser u = newUser(AppUser.Role.MEMBER);
        notice("초등 코딩 텃밭 교실", "가", inDays(5));
        notice("중등 코딩 텃밭 체험", "나", inDays(5));
        notice("청사 청소", "다", inDays(5));
        mvc.perform(get("/api/keywords/suggest").param("word", "코딩").with(as(u)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].word").value("텃밭"))
                .andExpect(jsonPath("$[0].count").value(2));
    }
}
