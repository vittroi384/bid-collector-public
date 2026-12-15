package kr.aicoschool.bid.web;

import kr.aicoschool.bid.notice.NoticeDraft;
import kr.aicoschool.bid.notice.Source;
import kr.aicoschool.bid.notice.Tags;
import kr.aicoschool.bid.user.AppUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CompanyIT extends WebTestBase {

    static final String RAW = """
            {"bidNtceNo":"L-1","bidNtceOrd":"000","asignBdgtAmt":"22000000","presmptPrce":"20000000","sucsfbidLwltRate":"87.745",
             "_licenseLimits":[{"group":"1","name":"소프트웨어사업자/1468"}],"_regions":["강원특별자치도"]}""";

    @AfterEach
    void reset() {
        jdbc.update("update company_profile set licenses = '{}', regions = '{강원}', report_recipients = '{sales@example.com}' where id = 1");
    }

    private long limited() {
        ingest.ingest(List.of(new NoticeDraft(Source.G2B, "L-1", "학교 소프트웨어 유지관리", "가상교육청", "가상교육청", "용역", "강원특별자치도",
                Instant.parse("2026-12-01T00:00:00Z"), inDays(10), "https://example.com/L-1", 20_000_000L, RAW, List.of())));
        return jdbc.queryForObject("select id from notice where source_key = 'L-1'", Long.class);
    }

    private List<String> tags(long id) {
        return jdbc.queryForList("select unnest(tags) from notice where id = ?", String.class, id);
    }

    @Test
    void 면허를_안_적었으면_면허_확인_적으면_다시_판정() throws Exception {
        AppUser admin = newUser(AppUser.Role.ADMIN);
        long id = limited();
        assertThat(tags(id)).contains(Tags.LICENSE_CHECK);

        mvc.perform(put("/api/company").with(as(admin)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"licenses\":[\" 1468 \",\"1468\",\"\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profile.licenses").value(org.hamcrest.Matchers.contains("1468")))
                .andExpect(jsonPath("$.profile.updatedByName").value(admin.getDisplayName()))
                .andExpect(jsonPath("$.rejudged").value(1));
        assertThat(tags(id)).contains(Tags.ELIGIBLE).doesNotContain(Tags.LICENSE_CHECK);

        // 자세히: 자격 판정 이유·면허 그룹, 참고 금액(배정예산 × 하한율)
        mvc.perform(get("/api/notices/" + id).with(as(admin)))
                .andExpect(jsonPath("$.eligibility.tag").value(Tags.ELIGIBLE))
                .andExpect(jsonPath("$.eligibility.licenseGroups[0][0]").value("소프트웨어사업자/1468"))
                .andExpect(jsonPath("$.priceGuide.baseAmount").value(22_000_000))
                .andExpect(jsonPath("$.priceGuide.lowerLimitAmount").value(19_303_900))
                .andExpect(jsonPath("$.scoreReasons", hasItem("참가 자격 맞음")));

        // 지역을 바꾸면 자격 없음 → 추천 점수에서 빠짐
        mvc.perform(put("/api/company").with(as(admin)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"regions\":[\"서울\"]}")).andExpect(status().isOk());
        assertThat(tags(id)).contains(Tags.INELIGIBLE).doesNotContain(Tags.ELIGIBLE);
        mvc.perform(get("/api/notices/" + id).with(as(admin)))
                .andExpect(jsonPath("$.scoreReasons", hasItem("참가 자격 없음")))
                .andExpect(jsonPath("$.scoreReasons", not(hasItem("참가 자격 맞음"))));
    }

    @Test
    void 새로_받은_공고도_회사_정보대로_표시되고_다시_받아도_바뀜으로_안_센다() {
        jdbc.update("update company_profile set licenses = '{소프트웨어사업자}' where id = 1");
        long id = limited();
        assertThat(tags(id)).contains(Tags.ELIGIBLE);
        Instant updated = jdbc.queryForObject("select updated_at from notice where id = ?", java.sql.Timestamp.class, id).toInstant();
        var counts = ingest.ingest(List.of(new NoticeDraft(Source.G2B, "L-1", "학교 소프트웨어 유지관리", "가상교육청", "가상교육청", "용역", "강원특별자치도",
                Instant.parse("2026-12-01T00:00:00Z"), jdbc.queryForObject("select deadline_at from notice where id = ?", java.sql.Timestamp.class, id).toInstant(),
                "https://example.com/L-1", 20_000_000L, RAW, List.of())));
        assertThat(counts.updated()).isZero();
        assertThat(jdbc.queryForObject("select updated_at from notice where id = ?", java.sql.Timestamp.class, id).toInstant()).isEqualTo(updated);
    }

    @Test
    void 고치기는_관리자만_메일_주소는_검사() throws Exception {
        AppUser member = newUser(AppUser.Role.MEMBER);
        AppUser admin = newUser(AppUser.Role.ADMIN);
        mvc.perform(get("/api/company").with(as(member))).andExpect(status().isOk())
                .andExpect(jsonPath("$.reportRecipients[0]").value("sales@example.com"))
                .andExpect(jsonPath("$.checklistTemplate", hasItem("사업자등록증")));
        mvc.perform(put("/api/company").with(as(member)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"licenses\":[]}"))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/company").with(as(admin)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reportRecipients\":[\"메일아님\"]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("메일 주소를 다시 확인해 주세요: 메일아님"));
    }
}
