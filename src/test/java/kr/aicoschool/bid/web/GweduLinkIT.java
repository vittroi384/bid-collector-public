package kr.aicoschool.bid.web;

import kr.aicoschool.bid.link.DuplicateGroups;
import kr.aicoschool.bid.notice.NoticeDraft;
import kr.aicoschool.bid.notice.Source;
import kr.aicoschool.bid.notice.Tags;
import kr.aicoschool.bid.user.AppUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/** 강원 교육청 게시판 글을 나라장터 공고번호로 나라장터 공고와 잇기 (진짜 PostgreSQL). */
class GweduLinkIT extends WebTestBase {

    @Autowired DuplicateGroups duplicates;

    private AppUser member;

    @BeforeEach
    void setUp() {
        jdbc.update("delete from notice_dup");
        member = newUser(AppUser.Role.MEMBER);
    }

    private long put(Source source, String key, String title, String org, Instant deadline, Long amount, String raw, String... tags) {
        ingest.ingest(List.of(new NoticeDraft(source, key, title, org, null, "용역", "강원",
                Instant.parse("2026-12-10T00:00:00Z"), deadline, "https://example.com/" + key, amount, raw, List.of(tags))));
        return jdbc.queryForObject("select id from notice where source = ? and source_key = ?", Long.class, source.name(), key);
    }

    // 목록 테스트는 묶기만 본다: 예시 제목에 V31 제외 키워드(매각·교복)가 있어 전체·제외 포함으로 센다
    @Test
    void 같은_나라장터_번호면_한_묶음이고_나라장터가_대표() throws Exception {
        Instant deadline = Instant.parse("2027-12-17T01:00:00Z");
        // 나라장터 쪽은 마감이 없어도(정보가 적어도) 번호로 이어지면 대표
        long g2b = put(Source.G2B, "R26BK01898979", "2026년 진광고 AI 융합교실 인테리어 공사", "강원특별자치도교육청 강원특별자치도원주교육지원청",
                null, null, "{\"bidNtceNo\":\"R26BK01898979\"}", Tags.SMALL_CONTRACT, Tags.GANGWON_EDU);
        long board = put(Source.GWEDU, "kwwje-7722088", "[공고]2026 진광고 AI 융합교실 인테리어 공사 소액 수의 견적 제출 안내 공고",
                "강원특별자치도원주교육지원청", deadline, null, "{\"seq\":\"7722088\",\"g2bNo\":\"R26BK01898979\",\"detailRead\":true}",
                Tags.GANGWON_EDU, Tags.SMALL_CONTRACT);
        // 같은 글이 도교육청 게시판에도(같은 출처 GWEDU 둘이어도 번호가 같으면 같은 묶음)
        long gwe = put(Source.GWEDU, "gwe-58700", "진광고 AI 융합교실 인테리어 공사 견적 공고", "강원특별자치도교육청", deadline, null,
                "{\"seq\":\"58700\",\"g2bNo\":\"R26BK01898979\",\"detailRead\":true}", Tags.GANGWON_EDU);
        // 번호가 없는 게시판 글(매각 공고 등)은 보통 공고
        long alone = put(Source.GWEDU, "kwwje-7722000", "관용차량 매각 공고", "강원특별자치도원주교육지원청", deadline, null,
                "{\"seq\":\"7722000\",\"detailRead\":true}", Tags.GANGWON_EDU);
        // 다른 번호
        long other = put(Source.GWEDU, "kwwje-7722001", "치악고 운동부 훈련물품 구입", "강원특별자치도원주교육지원청", deadline, null,
                "{\"seq\":\"7722001\",\"g2bNo\":\"R26BK09999999\",\"detailRead\":true}", Tags.GANGWON_EDU);

        var r = duplicates.rebuild();
        assertThat(r.groups()).isEqualTo(1);
        assertThat(r.notices()).isEqualTo(3);
        assertThat(jdbc.queryForObject("select notice_id from notice_dup where is_primary", Long.class)).isEqualTo(g2b);
        assertThat(duplicates.rebuild()).isEqualTo(r);

        // 목록: 한 줄로 보면 나라장터 + 번호 없는 글 + 다른 번호 글
        mvc.perform(get("/api/notices").param("relevantOnly", "false").param("includeExcluded", "true").param("collapseDuplicates", "true").with(as(member)))
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.items[*].id", containsInAnyOrder((int) g2b, (int) alone, (int) other)));
        mvc.perform(get("/api/notices").param("relevantOnly", "false").param("includeExcluded", "true").param("collapseDuplicates", "false").with(as(member)))
                .andExpect(jsonPath("$.total").value(5));

        // 상세: 나라장터 공고에 게시판 글 둘이 붙는다(화면은 "교육청 게시판에도 올라왔어요")
        mvc.perform(get("/api/notices/" + g2b).with(as(member)))
                .andExpect(jsonPath("$.duplicates[*].id", containsInAnyOrder((int) board, (int) gwe)))
                .andExpect(jsonPath("$.duplicates[*].source", everyItem(is("GWEDU"))))
                .andExpect(jsonPath("$.duplicates[0].sourceLabel").value("강원 교육청"))
                .andExpect(jsonPath("$.scoreReasons", hasItems("강원 교육 기관 발주", "소액 수의", "학교·교육청 소액 견적")));
        mvc.perform(get("/api/notices/" + board).with(as(member)))
                .andExpect(jsonPath("$.duplicates[*].id", hasItem((int) g2b)));
        mvc.perform(get("/api/notices/" + alone).with(as(member)))
                .andExpect(jsonPath("$.duplicates", hasSize(0)));

        // 강원교육 칩(표시 필터)
        mvc.perform(get("/api/notices").param("relevantOnly", "false").param("includeExcluded", "true").param("tag", Tags.GANGWON_EDU).param("collapseDuplicates", "true").with(as(member)))
                .andExpect(jsonPath("$.total").value(3));
    }

    @Test
    void 나라장터_공고가_아직_없으면_게시판_글끼리만() throws Exception {
        Instant deadline = Instant.parse("2027-12-17T01:00:00Z");
        long a = put(Source.GWEDU, "kwgned-1", "강릉 ○○초 교복 구매 입찰", "강원특별자치도강릉교육지원청", deadline, null,
                "{\"g2bNo\":\"R26BK01111111\",\"detailRead\":true}", Tags.GANGWON_EDU);
        long b = put(Source.GWEDU, "gwe-2", "[강릉교육지원청] ○○초 교복 구매 입찰", "강원특별자치도강릉교육지원청", deadline, null,
                "{\"g2bNo\":\"R26BK01111111\",\"detailRead\":true}", Tags.GANGWON_EDU);
        var r = duplicates.rebuild();
        assertThat(r.groups()).isEqualTo(1);
        mvc.perform(get("/api/notices").param("relevantOnly", "false").param("includeExcluded", "true").param("collapseDuplicates", "true").with(as(member)))
                .andExpect(jsonPath("$.total").value(1));

        // 나중에 나라장터 공고가 들어오면 다음 묶기에서 나라장터가 대표가 된다
        long g2b = put(Source.G2B, "R26BK01111111", "○○초 교복 구매", "강원특별자치도교육청 강원특별자치도강릉교육지원청 ○○초등학교",
                deadline, 30_000_000L, "{}", Tags.GANGWON_EDU);
        duplicates.rebuild();
        assertThat(jdbc.queryForObject("select notice_id from notice_dup where is_primary", Long.class)).isEqualTo(g2b);
        assertThat(jdbc.queryForList("select notice_id from notice_dup order by notice_id", Long.class)).containsExactly(a, b, g2b);
    }
}
