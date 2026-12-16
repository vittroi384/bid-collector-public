package kr.aicoschool.bid.web;

import kr.aicoschool.bid.ai.AiJudgeService;
import kr.aicoschool.bid.ai.AiModel;
import kr.aicoschool.bid.user.AppUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** AI 판정: 키가 없으면 꺼짐, 가짜 Claude 로 1차 거르기 → 2차 판정 → 목록 "AI 추천", 예산 멈춤, 회사 참고 글. */
class AiIT extends WebTestBase {

    @Autowired AiJudgeService judges;

    @AfterEach
    void reset() {
        jdbc.update("delete from ai_usage");
        jdbc.update("update company_profile set ai_context = '' where id = 1");
    }

    /** 가짜 Claude: 1차는 제목에 "코딩"이 든 공고만 통과, 2차는 85점 추천. 받은 질문을 모아 둔다. */
    private List<String> fakeClaude() {
        List<String> asked = new ArrayList<>();
        when(aiModel.available()).thenReturn(true);
        when(aiModel.call(anyString(), anyString(), anyString(), anyLong(), eq(AiJudgeService.ScreenAnswer.class))).thenAnswer(inv -> {
            String user = inv.getArgument(2);
            asked.add(user);
            List<AiJudgeService.ScreenItem> items = new ArrayList<>();
            Matcher m = Pattern.compile("id=(\\d+) \\| ([^|]+)").matcher(user);
            while (m.find()) {
                boolean pass = m.group(2).contains("코딩");
                items.add(new AiJudgeService.ScreenItem(Long.parseLong(m.group(1)), pass, pass ? "교육 분야" : "물품"));
            }
            return new AiModel.Reply<>(new AiJudgeService.ScreenAnswer(items), 1000, 200, 0, 0);
        });
        when(aiModel.call(anyString(), anyString(), anyString(), anyLong(), eq(AiJudgeService.JudgeAnswer.class))).thenAnswer(inv -> {
            asked.add(inv.getArgument(2));
            return new AiModel.Reply<>(new AiJudgeService.JudgeAnswer(85, "추천", "코딩 교육 운영 경험과 맞아요",
                    List.of("강원 지역"), List.of("[확인 필요] 실적 조건")), 5000, 800, 3000, 0);
        });
        return asked;
    }

    @Test
    void 키가_없으면_꺼져_있고_버튼은_503() throws Exception {
        AppUser u = newUser(AppUser.Role.MEMBER);
        long id = notice("초등 코딩 교실 운영", "가상교육청", inDays(10));
        judges.afterCollect();   // 키 없음 → 아무것도 안 함
        assertThat(jdbc.queryForObject("select count(*) from notice_ai", Long.class)).isZero();
        mvc.perform(get("/api/ai/status").with(as(u))).andExpect(jsonPath("$.enabled").value(false));
        mvc.perform(get("/api/notices/" + id + "/ai").with(as(u)))
                .andExpect(jsonPath("$.enabled").value(false)).andExpect(jsonPath("$.judge").doesNotExist());
        mvc.perform(post("/api/notices/" + id + "/ai/judge").with(as(u)).with(csrf())).andExpect(status().isServiceUnavailable());
        mvc.perform(post("/api/notices/" + id + "/ai/draft").with(as(u)).with(csrf())).andExpect(status().isServiceUnavailable());
    }

    @Test
    void 수집_뒤_1차로_거르고_통과한_것만_2차_판정_목록에서_AI_추천() throws Exception {
        List<String> asked = fakeClaude();
        jdbc.update("update company_profile set ai_context = '원주 코딩 교육 회사' where id = 1");
        AppUser u = newUser(AppUser.Role.MEMBER);
        long coding = notice("초등 코딩 교실 운영", "가상교육청", inDays(10));
        long desk = notice("사무용 책상 구매", "가상시청", inDays(10));
        long closed = notice("지난 코딩 캠프", "가상교육청", Instant.now().minusSeconds(3600));

        judges.afterCollect();

        assertThat(jdbc.queryForList("select notice_id from notice_ai where screen_pass", Long.class)).containsExactly(coding);
        assertThat(jdbc.queryForObject("select screen_pass from notice_ai where notice_id = ?", Boolean.class, desk)).isFalse();
        assertThat(jdbc.queryForObject("select count(*) from notice_ai where notice_id = ?", Long.class, closed)).isZero();   // 마감 지남은 안 봄
        assertThat(asked.getFirst()).contains("초등 코딩 교실 운영").doesNotContain("지난 코딩 캠프");
        assertThat(asked.get(1)).contains("공고문 첨부를 읽지 못했어");   // example.com 첨부는 안 받음(공공기관 주소만)

        // 2차 결과·추정 금액(하이쿠 1000/200 + 오퍼스 5000/800/캐시 3000)
        mvc.perform(get("/api/notices/" + coding + "/ai").with(as(u)))
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.judge.score").value(85))
                .andExpect(jsonPath("$.judge.verdict").value("추천"))
                .andExpect(jsonPath("$.judge.risks[0]").value("[확인 필요] 실적 조건"));
        double cost = jdbc.queryForObject("select sum(cost_usd)::float8 from ai_usage where ok", Double.class);
        assertThat(cost).isCloseTo((1000 * 0.10 + 200 * 0.50 + 5000 * 4.0 + 800 * 20.0 + 3000 * 0.20) / 1e6, org.assertj.core.data.Offset.offset(1e-6));

        // 목록: AI 점수가 같이 오고, "AI 추천"만 켜면 판정 받은 것만(키워드 관련 공고 여부와 상관없이)
        mvc.perform(get("/api/notices").param("aiPick", "true").with(as(u)))
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].id").value(coding))
                .andExpect(jsonPath("$.items[0].aiScore").value(85))
                .andExpect(jsonPath("$.items[0].aiVerdict").value("추천"));

        // 다시 돌려도 이미 본 공고는 또 묻지 않는다
        int before = asked.size();
        judges.afterCollect();
        assertThat(asked).hasSize(before);
    }

    @Test
    void 이번_달_예산을_다_쓰면_멈춘다() throws Exception {
        fakeClaude();
        AppUser u = newUser(AppUser.Role.MEMBER);
        long id = notice("초등 코딩 교실 운영", "가상교육청", inDays(10));
        jdbc.update("insert into ai_usage (at, purpose, model, cost_usd, ok) values (?, 'judge', 'claude-opus-5-5', 1000, true)",
                Timestamp.from(Instant.now()));
        mvc.perform(post("/api/notices/" + id + "/ai/judge").with(as(u)).with(csrf()))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.message", containsString("예산")));
        judges.afterCollect();   // 예외 없이 넘어간다
        assertThat(jdbc.queryForObject("select count(*) from notice_ai", Long.class)).isZero();
    }

    @Test
    void 회사_참고_글은_관리자만_바꾸고_판정_지시에_들어간다() throws Exception {
        List<String> asked = fakeClaude();
        AppUser member = newUser(AppUser.Role.MEMBER);
        AppUser admin = newUser(AppUser.Role.ADMIN);
        mvc.perform(put("/api/ai/context").with(as(member)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"text\":\"x\"}")).andExpect(status().isForbidden());
        mvc.perform(put("/api/ai/context").with(as(admin)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"  원주 AI 교육 회사, 강사 30명  \"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.text").value("원주 AI 교육 회사, 강사 30명"));

        long id = notice("초등 코딩 교실 운영", "가상교육청", inDays(10));
        org.mockito.ArgumentCaptor<String> system = org.mockito.ArgumentCaptor.forClass(String.class);
        mvc.perform(post("/api/notices/" + id + "/ai/judge").with(as(member)).with(csrf())).andExpect(status().isOk());
        org.mockito.Mockito.verify(aiModel).call(eq("claude-opus-5-5"), system.capture(), any(), anyLong(), eq(AiJudgeService.JudgeAnswer.class));
        assertThat(system.getValue()).contains("원주 AI 교육 회사, 강사 30명").contains("[확인 필요]");
        assertThat(asked).hasSize(1);
    }
}
