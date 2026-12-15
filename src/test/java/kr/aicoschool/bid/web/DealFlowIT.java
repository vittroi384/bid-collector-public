package kr.aicoschool.bid.web;

import kr.aicoschool.bid.user.AppUser;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DealFlowIT extends WebTestBase {

    private ResultActions move(AppUser u, long dealId, String to) throws Exception {
        return mvc.perform(post("/api/deals/" + dealId + "/status").with(as(u)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"" + to + "\"}"));
    }

    private long createDeal(AppUser u, long noticeId) throws Exception {
        String json = mvc.perform(post("/api/notices/" + noticeId + "/deal").with(as(u)).with(csrf()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return Long.parseLong(json.replaceAll("^\\{\"id\":(\\d+).*", "$1"));
    }

    @Test
    void 관심을_두_번_눌러도_딜은_하나_담당은_누른_사람() throws Exception {
        AppUser u = newUser(AppUser.Role.MEMBER);
        long n = notice("AI 코딩 캠프 운영", "가상시청", inDays(10));
        long first = createDeal(u, n);
        long again = createDeal(u, n);
        org.assertj.core.api.Assertions.assertThat(again).isEqualTo(first);
        mvc.perform(get("/api/deals/" + first).with(as(u)))
                .andExpect(jsonPath("$.status").value("INTEREST"))
                .andExpect(jsonPath("$.assignee.id").value(u.getId()))
                .andExpect(jsonPath("$.history", hasSize(1)));
    }

    @Test
    void 단계를_옮기면_기록이_남고_수주는_제출_뒤에만() throws Exception {
        AppUser u = newUser(AppUser.Role.MEMBER);
        long dealId = createDeal(u, notice("홍보 영상 제작", "예시군청", inDays(10)));

        move(u, dealId, "WON").andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("수주는 제출한 뒤에만 고를 수 있어요"));
        move(u, dealId, "INTEREST").andExpect(status().isConflict());   // 같은 단계

        move(u, dealId, "REVIEW").andExpect(status().isOk());
        move(u, dealId, "SUBMITTED").andExpect(status().isOk());
        move(u, dealId, "WON").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("WON"))
                .andExpect(jsonPath("$.statusLabel").value("수주"))
                .andExpect(jsonPath("$.history", hasSize(4)))
                .andExpect(jsonPath("$.history[0].from").doesNotExist())
                .andExpect(jsonPath("$.history[0].to").value("INTEREST"))
                .andExpect(jsonPath("$.history[3].from").value("SUBMITTED"))
                .andExpect(jsonPath("$.history[3].to").value("WON"))
                .andExpect(jsonPath("$.history[3].by.id").value(u.getId()));

        // 잘못 누른 결과는 고칠 수 있다(수주 → 탈락)
        move(u, dealId, "LOST").andExpect(status().isOk());
        move(u, dealId, "DROPPED").andExpect(status().isOk());
    }

    @Test
    void 담당_금액_내부마감_메모() throws Exception {
        AppUser u = newUser(AppUser.Role.MEMBER);
        AppUser other = newUser(AppUser.Role.MEMBER);
        long dealId = createDeal(u, notice("누리집 고도화", "예시시청", inDays(10)));

        mvc.perform(put("/api/deals/" + dealId).with(as(u)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assigneeId\":" + other.getId() + ",\"bidAmount\":12000000,\"dueDate\":\"2027-01-05\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assignee.id").value(other.getId()))
                .andExpect(jsonPath("$.bidAmount").value(12000000))
                .andExpect(jsonPath("$.dueDate").value("2027-01-05"));
        mvc.perform(put("/api/deals/" + dealId).with(as(u)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assigneeId\":999999}"))
                .andExpect(status().isBadRequest());

        mvc.perform(post("/api/deals/" + dealId + "/notes").with(as(u)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"body\":\"과업지시서 확인\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.notes", hasSize(1)))
                .andExpect(jsonPath("$.notes[0].body").value("과업지시서 확인"))
                .andExpect(jsonPath("$.notes[0].author.id").value(u.getId()));
        mvc.perform(post("/api/deals/" + dealId + "/notes").with(as(u)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"body\":\"   \"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void 보드는_단계별_칸과_내_것만_보기() throws Exception {
        AppUser u = newUser(AppUser.Role.MEMBER);
        AppUser other = newUser(AppUser.Role.MEMBER);
        long mineDeal = createDeal(u, notice("AI 교육", "가상시청", inDays(3)));
        createDeal(other, notice("영상 제작", "가상시청", inDays(4)));
        move(u, mineDeal, "REVIEW");

        mvc.perform(get("/api/board").with(as(u)))
                .andExpect(jsonPath("$", hasSize(6)))
                .andExpect(jsonPath("$[0].status").value("INTEREST"))
                .andExpect(jsonPath("$[0].count").value(1))
                .andExpect(jsonPath("$[1].cards[0].dealId").value(mineDeal));
        mvc.perform(get("/api/board").param("mine", "true").with(as(u)))
                .andExpect(jsonPath("$[0].count").value(0))
                .andExpect(jsonPath("$[1].count").value(1));
    }

    @Test
    void 관심_단계는_해제되고_검토_뒤로는_포기로() throws Exception {
        AppUser u = newUser(AppUser.Role.MEMBER);
        long n = notice("코딩 교실 운영", "가상시청", inDays(10));
        createDeal(u, n);
        mvc.perform(delete("/api/notices/" + n + "/deal").with(as(u)).with(csrf())).andExpect(status().isOk());
        mvc.perform(delete("/api/notices/" + n + "/deal").with(as(u)).with(csrf())).andExpect(status().isNotFound());
        long again = createDeal(u, n);   // 해제한 뒤 다시 관심 가능
        move(u, again, "REVIEW").andExpect(status().isOk());
        mvc.perform(delete("/api/notices/" + n + "/deal").with(as(u)).with(csrf())).andExpect(status().isConflict());
    }

    @Test
    void 없는_공고나_딜은_404() throws Exception {
        AppUser u = newUser(AppUser.Role.MEMBER);
        mvc.perform(post("/api/notices/999999/deal").with(as(u)).with(csrf())).andExpect(status().isNotFound());
        move(u, 999999, "REVIEW").andExpect(status().isNotFound());
    }
}
