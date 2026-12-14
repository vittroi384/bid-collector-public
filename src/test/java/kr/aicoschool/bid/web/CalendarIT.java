package kr.aicoschool.bid.web;

import kr.aicoschool.bid.notice.NoticeDraft;
import kr.aicoschool.bid.notice.Source;
import kr.aicoschool.bid.user.AppUser;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class CalendarIT extends WebTestBase {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    /** 언제 돌려도 미래가 되게 두 달 뒤 달을 쓴다 */
    private static final LocalDate MONTH = LocalDate.now(KST).plusMonths(2).withDayOfMonth(1);

    private String day(int d) {
        return MONTH.withDayOfMonth(d).toString();
    }

    /** 나라장터 원본 모양(실제 수집 데이터의 필드 이름)으로 현장설명회·참가자격 등록 마감이 있는 공고 */
    private long g2bWithSiteVisit(String key) {
        String raw = "{\"bidNtceNo\":\"" + key + "\",\"dcmtgOprtnDt\":\"" + day(12) + " 14:00:00\",\"dcmtgOprtnPlce\":\"가상시청 3층 회의실\","
                + "\"bidQlfctRgstDt\":\"" + day(19) + " 18:00\",\"pqApplDocRcptDt\":\"\"}";
        ingest.ingest(List.of(new NoticeDraft(Source.G2B, key, "AI 코딩 캠프 운영 용역", "가상시청", null, "용역", null,
                MONTH.minusDays(3).atStartOfDay(KST).toInstant(), MONTH.withDayOfMonth(20).atTime(10, 0).atZone(KST).toInstant(),
                "https://example.com/" + key, 30_000_000L, raw, List.of())));
        return jdbc.queryForObject("select id from notice where source_key = ?", Long.class, key);
    }

    private long deal(AppUser u, long noticeId) throws Exception {
        String json = mvc.perform(post("/api/notices/" + noticeId + "/deal").with(as(u)).with(csrf()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return Long.parseLong(json.replaceAll("^\\{\"id\":(\\d+).*", "$1"));
    }

    @Test
    void 영업_중인_공고는_마감_현장설명회_참가등록_우리마감이_날짜순으로() throws Exception {
        AppUser u = newUser(AppUser.Role.MEMBER);
        long n = g2bWithSiteVisit("CAL-1");
        long d = deal(u, n);
        mvc.perform(put("/api/deals/" + d).with(as(u)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"assigneeId\":" + u.getId() + ",\"dueDate\":\"" + day(15) + "\"}")).andExpect(status().isOk());
        // 영업 안 하는 열린 공고: 기본에서는 안 보임
        notice("디지털 교육 운영", "예시군청", MONTH.withDayOfMonth(20).atTime(15, 0).atZone(KST).toInstant());

        mvc.perform(get("/api/calendar").param("from", day(1)).param("to", day(28)).with(as(u)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.events", hasSize(4)))
                .andExpect(jsonPath("$.events[0].type").value("SITE_VISIT"))
                .andExpect(jsonPath("$.events[0].place").value("가상시청 3층 회의실"))
                .andExpect(jsonPath("$.events[0].date").value(day(12)))
                .andExpect(jsonPath("$.events[1].type").value("DUE"))
                .andExpect(jsonPath("$.events[1].allDay").value(true))
                .andExpect(jsonPath("$.events[2].type").value("QUALIFY"))
                .andExpect(jsonPath("$.events[3].type").value("DEADLINE"))
                .andExpect(jsonPath("$.events[3].noticeId").value(n))
                .andExpect(jsonPath("$.events[3].dealStatus").value("INTEREST"))
                .andExpect(jsonPath("$.events[3].pipeline").value(true));

        // 전체 공고 마감도 보기: 영업 안 하는 공고의 마감이 더해지고, 그날 전체 수가 따로 온다
        mvc.perform(get("/api/calendar").param("from", day(1)).param("to", day(28)).param("all", "true").with(as(u)))
                .andExpect(jsonPath("$.events", hasSize(5)))
                .andExpect(jsonPath("$.events[4].pipeline").value(false))
                .andExpect(jsonPath("$.otherDeadlines['" + day(20) + "']").value(1));
    }

    @Test
    void 내_담당만_보기와_기간_제한() throws Exception {
        AppUser u = newUser(AppUser.Role.MEMBER);
        AppUser other = newUser(AppUser.Role.MEMBER);
        deal(u, g2bWithSiteVisit("CAL-2"));
        mvc.perform(get("/api/calendar").param("from", day(1)).param("to", day(28)).param("mine", "true").with(as(other)))
                .andExpect(jsonPath("$.events", hasSize(0)));
        mvc.perform(get("/api/calendar").param("from", day(1)).param("to", day(28)).param("mine", "true").with(as(u)))
                .andExpect(jsonPath("$.events", hasSize(3)));
        mvc.perform(get("/api/calendar").param("from", day(1)).param("to", MONTH.plusMonths(3).toString()).with(as(u)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void 내_일정_ics_파일() throws Exception {
        AppUser u = newUser(AppUser.Role.MEMBER);
        long d = deal(u, g2bWithSiteVisit("CAL-3"));
        mvc.perform(put("/api/deals/" + d).with(as(u)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"assigneeId\":" + u.getId() + ",\"dueDate\":\"" + day(15) + "\"}")).andExpect(status().isOk());

        var res = mvc.perform(get("/api/calendar/my.ics").with(as(u)))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", org.hamcrest.Matchers.startsWith("text/calendar")))
                .andReturn().getResponse();
        String ics = res.getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        String site = MONTH.withDayOfMonth(12).atTime(14, 0).atZone(KST).withZoneSameInstant(ZoneId.of("UTC"))
                .format(DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'"));
        assertThat(ics).startsWith("BEGIN:VCALENDAR\r\n").endsWith("END:VCALENDAR\r\n")
                .contains("DTSTART:" + site)
                .contains("DTSTART;VALUE=DATE:" + MONTH.withDayOfMonth(15).format(DateTimeFormatter.BASIC_ISO_DATE))
                .contains("LOCATION:가상시청 3층 회의실")
                .contains("SUMMARY:[현장설명회] AI 코딩 캠프 운영 용역");
        assertThat(ics.split("BEGIN:VEVENT", -1)).hasSize(5);   // 현장설명회·우리 마감·참가등록·공고 마감
    }
}
