package kr.aicoschool.bid.web;

import kr.aicoschool.bid.user.AppUser;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ChecklistIT extends WebTestBase {

    @Test
    void 더하고_체크하고_지우기_같은_줄은_한_번만() throws Exception {
        AppUser u = newUser(AppUser.Role.MEMBER);
        long n = notice("AI 교육 운영", "가상군청", inDays(5));
        String deal = mvc.perform(post("/api/notices/" + n + "/deal").with(as(u)).with(csrf())).andReturn().getResponse().getContentAsString();
        long dealId = Long.parseLong(deal.replaceAll("^\\{\"id\":(\\d+).*", "$1"));

        mvc.perform(post("/api/deals/" + dealId + "/checklist").with(as(u)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"texts\":[\"사업자등록증\",\" 사업자등록증 \",\"실적증명서\",\"\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].text").value("사업자등록증"));
        String list = mvc.perform(post("/api/deals/" + dealId + "/checklist").with(as(u)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"texts\":[\"실적증명서\",\"제안서\"]}"))
                .andExpect(jsonPath("$", hasSize(3))).andReturn().getResponse().getContentAsString();
        long first = Long.parseLong(list.replaceAll("^\\[\\{\"id\":(\\d+).*", "$1"));

        mvc.perform(patch("/api/checklist/" + first).with(as(u)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"done\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.done").value(true))
                .andExpect(jsonPath("$.doneByName").value(u.getDisplayName()));
        mvc.perform(delete("/api/checklist/" + first).with(as(u)).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(delete("/api/checklist/" + first).with(as(u)).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(get("/api/deals/" + dealId + "/checklist").with(as(u))).andExpect(jsonPath("$", hasSize(2)));
        mvc.perform(get("/api/deals/999999/checklist").with(as(u))).andExpect(status().isNotFound());
    }
}
