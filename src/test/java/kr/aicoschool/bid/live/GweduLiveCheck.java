package kr.aicoschool.bid.live;

import kr.aicoschool.bid.collect.CollectionService;
import kr.aicoschool.bid.collect.IngestService;
import kr.aicoschool.bid.collect.gwedu.GweduCollector;
import kr.aicoschool.bid.link.DuplicateGroups;
import kr.aicoschool.bid.notice.NoticeDraft;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * 강원 교육청 게시판을 진짜로 한 번 받아(수집 예절 그대로) 저장·묶기까지 해 보고 build/gwedu-live-report.md 로 남긴다.
 * DB 는 BID_GWEDU_DB_URL(일회용 DB, 예: 실데이터 DB 를 복사해 둔 컨테이너). 실서버 DB 를 넣지 말 것: 저장하고 마이그레이션도 돈다.
 * ./gradlew liveCheck --tests '*GweduLiveCheck'
 */
@Tag("live")
@EnabledIfEnvironmentVariable(named = "BID_GWEDU_DB_URL", matches = ".+")
@SpringBootTest(properties = {"spring.datasource.url=${BID_GWEDU_DB_URL}", "spring.datasource.username=bid",
        "spring.datasource.password=${BID_GWEDU_DB_PASSWORD:bid-local}"})
class GweduLiveCheck {

    @Autowired GweduCollector collector;
    @Autowired IngestService ingest;
    @Autowired DuplicateGroups duplicates;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean CollectionService collection;   // 다른 출처는 부르지 않는다

    @Test
    void 강원_교육청_게시판_한_번() throws Exception {
        long t = System.currentTimeMillis();
        List<NoticeDraft> drafts = collector.fetch(null);
        long ms = System.currentTimeMillis() - t;
        IngestService.Counts counts = ingest.ingest(drafts);
        var groups = duplicates.rebuild();

        StringBuilder sb = new StringBuilder("# 강원 교육청 게시판 실제 수집\n\n");
        sb.append("받음 ").append(counts.fetched()).append("건 (새로 ").append(counts.inserted()).append(", 바뀜 ").append(counts.updated())
                .append("), 걸린 시간 ").append(ms / 1000).append("초\n\n");
        Map<String, Object> s = jdbc.queryForMap("""
                select count(*) as total,
                       count(*) filter (where raw like '%"detailRead":true%') as detail_read,
                       count(*) filter (where nullif(bid_try_jsonb(raw) ->> 'g2bNo', '') is not null) as with_no,
                       count(*) filter (where deadline_at is not null) as with_deadline,
                       count(*) filter (where posted_at is null) as no_posted,
                       count(*) filter (where '소액수의' = any(tags)) as small
                from notice where source = 'GWEDU'""");
        sb.append("GWEDU 전체 ").append(s).append("\n\n");
        Integer linked = jdbc.queryForObject("""
                select count(*) from notice n join notice_dup d on d.notice_id = n.id
                where n.source = 'GWEDU' and exists (select 1 from notice_dup d2 join notice g on g.id = d2.notice_id
                                                     where d2.group_id = d.group_id and g.source = 'G2B' and d2.is_primary)""", Integer.class);
        Integer hidden = jdbc.queryForObject("select count(*) from notice n join notice_dup d on d.notice_id = n.id where n.source = 'GWEDU' and not d.is_primary", Integer.class);
        Integer noButMissing = jdbc.queryForObject("""
                select count(*) from notice n where n.source = 'GWEDU' and nullif(bid_try_jsonb(n.raw) ->> 'g2bNo', '') is not null
                  and not exists (select 1 from notice g where g.source = 'G2B' and g.source_key = bid_try_jsonb(n.raw) ->> 'g2bNo')""", Integer.class);
        sb.append("나라장터 공고와 이어짐 ").append(linked).append("건, 목록에서 숨는 게시판 글 ").append(hidden)
                .append("건, 번호는 있지만 그 나라장터 공고가 DB 에 없음 ").append(noButMissing).append("건\n");
        sb.append("묶기 전체: ").append(groups).append("\n\n");
        sb.append("강원교육 표시(전체 출처): ").append(jdbc.queryForList(
                "select source, count(*) from notice where '강원교육' = any(tags) group by source order by source")).append("\n\n");
        sb.append("## 게시판별 건수\n\n").append(jdbc.queryForList(
                "select bid_try_jsonb(raw) ->> 'board' as board, count(*) from notice where source = 'GWEDU' group by 1 order by 2 desc")).append("\n\n");
        sb.append("## 이어진 것 (앞 15)\n\n");
        jdbc.queryForList("""
                select n.source_key, n.title, g.source_key as g2b, g.title as g2b_title
                from notice n join notice g on g.source = 'G2B' and g.source_key = bid_try_jsonb(n.raw) ->> 'g2bNo'
                where n.source = 'GWEDU' order by n.id limit 15""").forEach(r -> sb.append("- ").append(r).append("\n"));
        sb.append("\n## 상세 읽은 글 (앞 15)\n\n");
        jdbc.queryForList("""
                select source_key, title, organization, posted_at, deadline_at, bid_try_jsonb(raw) ->> 'g2bNo' as no, tags
                from notice where source = 'GWEDU' and raw like '%"detailRead":true%' order by posted_at desc nulls last limit 15""")
                .forEach(r -> sb.append("- ").append(r).append("\n"));
        Path out = Path.of(System.getProperty("user.dir"), System.getenv().getOrDefault("BID_BUILD_DIR", "build"), "gwedu-live-report.md");
        Files.writeString(out, sb.toString());
        System.out.println(sb);
    }
}
