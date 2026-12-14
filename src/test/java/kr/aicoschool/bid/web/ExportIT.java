package kr.aicoschool.bid.web;

import kr.aicoschool.bid.user.AppUser;
import org.dhatim.fastexcel.reader.CellType;
import org.dhatim.fastexcel.reader.ReadableWorkbook;
import org.dhatim.fastexcel.reader.ReadingOptions;
import org.dhatim.fastexcel.reader.Row;
import org.dhatim.fastexcel.reader.Sheet;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ExportIT extends WebTestBase {

    private static List<Row> rows(byte[] xlsx, int sheet) throws Exception {
        try (ReadableWorkbook wb = new ReadableWorkbook(new ByteArrayInputStream(xlsx), new ReadingOptions(true, false))) {
            Sheet s = wb.getSheet(sheet).orElseThrow();
            return s.read();
        }
    }

    @Test
    void 공고_목록은_지금_조건대로_한국어_머리_숫자_금액_엑셀_날짜() throws Exception {
        AppUser u = newUser(AppUser.Role.MEMBER);
        notice("AI 코딩 캠프 운영", "가상시청", inDays(5), "강원제한");
        notice("AI 코딩 교실 운영", "가상군청", inDays(9));
        notice("홍보 영상 제작", "가상시청", inDays(3));

        byte[] file = mvc.perform(get("/api/export/notices.xlsx").param("q", "코딩").param("sort", "DEADLINE").with(as(u)))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", org.hamcrest.Matchers.startsWith("application/vnd.openxmlformats")))
                .andExpect(header().string("X-Total-Count", "2"))
                .andExpect(header().string("X-Exported-Count", "2"))
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString(".xlsx")))
                .andReturn().getResponse().getContentAsByteArray();

        List<Row> rows = rows(file, 0);
        assertThat(rows).hasSize(3);
        assertThat(rows.get(0).getCellText(0)).isEqualTo("마감");
        assertThat(rows.get(0).getCellText(1)).isEqualTo("공고명");
        assertThat(rows.get(0).getCellText(3)).isEqualTo("금액(원)");
        assertThat(rows.get(1).getCellText(1)).isEqualTo("AI 코딩 캠프 운영");   // 마감순
        assertThat(rows.get(1).getCell(3).getType()).isEqualTo(CellType.NUMBER);
        assertThat(rows.get(1).getCellAsNumber(3)).contains(new BigDecimal("1000000"));
        assertThat(rows.get(1).getCell(0).getType()).isEqualTo(CellType.NUMBER);   // 엑셀 날짜는 숫자 + 날짜 형식
        assertThat(rows.get(1).getCell(0).getDataFormatString()).contains("yyyy");
        assertThat(rows.get(1).getCellText(5)).isEqualTo("강원제한");
        assertThat(rows(file, 1).get(2).getCellText(1)).isEqualTo("2건");   // 안내 시트

        Integer logged = jdbc.queryForObject("select count(*) from audit_log where user_id = ? and action = 'EXPORT'", Integer.class, u.getId());
        assertThat(logged).isEqualTo(1);
    }

    @Test
    void 파이프라인은_딜마다_한_줄() throws Exception {
        AppUser u = newUser(AppUser.Role.MEMBER);
        long n = notice("AI 교육 운영", "가상시청", inDays(5));
        String json = mvc.perform(post("/api/notices/" + n + "/deal").with(as(u)).with(csrf()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        long dealId = Long.parseLong(json.replaceAll("^\\{\"id\":(\\d+).*", "$1"));
        mvc.perform(put("/api/deals/" + dealId).with(as(u)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"assigneeId\":" + u.getId() + ",\"bidAmount\":12000000,\"dueDate\":\"2027-01-05\"}")).andExpect(status().isOk());

        byte[] file = mvc.perform(get("/api/export/pipeline.xlsx").param("mine", "true").with(as(u)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        List<Row> rows = rows(file, 0);
        assertThat(rows).hasSize(2);
        assertThat(rows.get(0).getCellText(0)).isEqualTo("단계");
        assertThat(rows.get(1).getCellText(0)).isEqualTo("관심");
        assertThat(rows.get(1).getCellAsNumber(6)).contains(new BigDecimal("12000000"));
        assertThat(rows.get(1).getCellAsDate(4).orElseThrow().toLocalDate()).hasToString("2027-01-05");
    }
}
