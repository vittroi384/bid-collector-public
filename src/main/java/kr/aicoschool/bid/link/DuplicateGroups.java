package kr.aicoschool.bid.link;

import kr.aicoschool.bid.collect.AfterCollect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * 여러 출처 같은 공고 묶기. 수집이 끝날 때마다(그리고 서버가 뜰 때 한 번) notice_dup 을 통째로 다시 만든다.
 * - 대상: 사전규격 뺀 공고 중 마감이 없거나 30일 안에 지난 것, 최근 1년 안에 처음 본 것(나라장터가 쌓여도 계산이 커지지 않게).
 * - 비교 수를 줄이려고 두 글자 묶음 색인으로 후보만 고른 뒤 DuplicateRules.same 으로 판단.
 * - 묶음 안에 같은 출처가 둘 생기면(A~B, B~C 로 A·C 가 같은 출처) 잇지 않는다 → 한 묶음엔 출처마다 한 건.
 * - 대표(is_primary): 마감 있음 > 금액 있음 > 원문 주소 있음 > 출처 순서(PRIORITY) > 먼저 들어온 것.
 * - 나라장터 공고번호 규칙(먼저 적용): 강원 교육청 게시판(GWEDU) 글 본문의 나라장터 번호(raw.g2bNo)가 같은 글끼리,
 *   그리고 그 번호의 나라장터 공고(G2B source_key)와 한 묶음. 번호가 같으면 같은 공고이므로 제목 규칙과 출처 한 건 제한을 보지 않는다
 *   (지원청 게시판과 도교육청 게시판에 같은 글이 둘 다 올라오는 경우). 이렇게 이어진 묶음은 나라장터 공고가 대표.
 */
@Service
public class DuplicateGroups implements AfterCollect {

    private static final Logger log = LoggerFactory.getLogger(DuplicateGroups.class);
    /** 너무 흔한 두 글자(예: "지원")는 후보 고르기에 안 쓴다 */
    private static final int COMMON_GRAM = 400;
    private static final List<String> PRIORITY = List.of("G2B", "BIZINFO", "KSTARTUP", "GWTP", "MSIT", "KOCCA", "MOEF", "GWD", "GOV24", "GWEDU");

    public record Result(int groups, int notices) {
    }

    /** g2bNo: 나라장터 공고번호(G2B 는 source_key, GWEDU 는 본문에서 읽은 번호, 나머지는 null) */
    record Row(DuplicateRules.Item item, boolean hasAmount, boolean hasUrl, String g2bNo) {
        Row(DuplicateRules.Item item, boolean hasAmount, boolean hasUrl) {
            this(item, hasAmount, hasUrl, null);
        }
    }

    private final NamedParameterJdbcTemplate jdbc;
    private final Clock clock;
    private final TransactionTemplate tx;

    public DuplicateGroups(NamedParameterJdbcTemplate jdbc, Clock clock, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.tx = tx;
    }

    @Override
    public void afterCollect() {
        rebuild();
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onStart() {
        try {
            rebuild();
        } catch (RuntimeException e) {
            log.error("같은 공고 묶기 실패(서버 시작)", e);
        }
    }

    /** 지우고 다시 넣기를 한 트랜잭션으로(중간에 목록이 묶음 없이 보이지 않게). */
    public Result rebuild() {
        return tx.execute(s -> rebuildNow());
    }

    private Result rebuildNow() {
        Instant now = clock.instant();
        var p = new MapSqlParameterSource()
                .addValue("closed", Timestamp.from(now.minus(Duration.ofDays(30))))
                .addValue("seen", Timestamp.from(now.minus(Duration.ofDays(365))));
        List<Row> rows = jdbc.query("""
                select id, source, title, organization, demand_org, deadline_at, amount is not null as has_amount, detail_url is not null as has_url,
                       case source when 'G2B' then source_key when 'GWEDU' then nullif(bid_try_jsonb(raw) ->> 'g2bNo', '') end as g2b_no
                from notice
                where source not in ('G2B_PRESPEC', 'G2B_AWARD')
                  and (deadline_at is null or deadline_at >= :closed) and first_seen_at >= :seen
                order by id
                """, p, (rs, i) -> {
            Timestamp d = rs.getTimestamp("deadline_at");
            return new Row(new DuplicateRules.Item(rs.getLong("id"), rs.getString("source"), rs.getString("title"),
                    rs.getString("organization"), rs.getString("demand_org"), d == null ? null : d.toInstant()),
                    rs.getBoolean("has_amount"), rs.getBoolean("has_url"), rs.getString("g2b_no"));
        });
        List<List<Row>> groups = group(rows);
        jdbc.getJdbcTemplate().update("delete from notice_dup");
        List<MapSqlParameterSource> batch = new ArrayList<>();
        int notices = 0;
        for (List<Row> g : groups) {
            long groupId = g.stream().mapToLong(r -> r.item().id()).min().orElseThrow();
            Row primary = numberLinkedG2b(g).orElseGet(() -> g.stream().max(PRIMARY_ORDER).orElseThrow());
            for (Row r : g) {
                batch.add(new MapSqlParameterSource().addValue("id", r.item().id()).addValue("g", groupId)
                        .addValue("p", r == primary));
                notices++;
            }
        }
        if (!batch.isEmpty()) {
            jdbc.batchUpdate("insert into notice_dup (notice_id, group_id, is_primary) values (:id, :g, :p)",
                    batch.toArray(MapSqlParameterSource[]::new));
        }
        log.info("같은 공고 묶기: 대상 {}건 → 묶음 {}개({}건)", rows.size(), groups.size(), notices);
        return new Result(groups.size(), notices);
    }

    private static final Comparator<Row> PRIMARY_ORDER = Comparator
            .comparing((Row r) -> r.item().deadline() != null)
            .thenComparing(Row::hasAmount)
            .thenComparing(Row::hasUrl)
            .thenComparing((Row r) -> -priority(r.item().source()))
            .thenComparing((Row r) -> -r.item().id());

    /** 묶음 안에 같은 번호의 다른 글이 있는 나라장터 공고(있으면 대표) */
    static Optional<Row> numberLinkedG2b(List<Row> g) {
        return g.stream().filter(r -> "G2B".equals(r.item().source()) && r.g2bNo() != null
                && g.stream().anyMatch(o -> o != r && r.g2bNo().equals(o.g2bNo()))).findFirst();
    }

    private static int priority(String source) {
        int i = PRIORITY.indexOf(source);
        return i < 0 ? PRIORITY.size() : i;
    }

    /** 2건 이상인 묶음만 돌려준다. */
    static List<List<Row>> group(List<Row> rows) {
        List<DuplicateRules.Prepared> prepared = new ArrayList<>();
        for (Row r : rows) {
            prepared.add(new DuplicateRules.Prepared(r.item()));
        }
        Map<String, List<Integer>> index = new HashMap<>();
        for (int i = 0; i < prepared.size(); i++) {
            if (!prepared.get(i).usable()) continue;
            for (String g : prepared.get(i).grams) {
                index.computeIfAbsent(g, k -> new ArrayList<>()).add(i);
            }
        }
        // 묶음(합집합-찾기). 각 묶음이 가진 출처를 같이 들고 다닌다
        int[] parent = new int[rows.size()];
        List<Set<String>> sources = new ArrayList<>();
        for (int i = 0; i < parent.length; i++) {
            parent[i] = i;
            sources.add(new HashSet<>(Set.of(rows.get(i).item().source())));
        }
        // 나라장터 번호가 같은 것끼리 먼저 잇는다(출처가 겹쳐도)
        Map<String, Integer> byNumber = new HashMap<>();
        for (int i = 0; i < rows.size(); i++) {
            String no = rows.get(i).g2bNo();
            if (no == null) continue;
            Integer first = byNumber.putIfAbsent(no, i);
            if (first == null) continue;
            int ra = find(parent, first);
            int rb = find(parent, i);
            if (ra == rb) continue;
            parent[rb] = ra;
            sources.get(ra).addAll(sources.get(rb));
        }
        for (int i = 0; i < prepared.size(); i++) {
            DuplicateRules.Prepared a = prepared.get(i);
            if (!a.usable()) continue;
            // 후보: 흔하지 않은 두 글자를 하나라도 같이 가진, 나보다 뒤의 공고
            Set<Integer> candidates = new TreeSet<>();
            for (String g : a.grams) {
                List<Integer> posting = index.get(g);
                if (posting != null && posting.size() <= COMMON_GRAM) {
                    for (int j : posting) {
                        if (j > i) candidates.add(j);
                    }
                }
            }
            for (int j : candidates) {
                if (!DuplicateRules.same(a, prepared.get(j))) continue;
                int ra = find(parent, i);
                int rb = find(parent, j);
                if (ra == rb || !Collections.disjoint(sources.get(ra), sources.get(rb))) continue;
                parent[rb] = ra;
                sources.get(ra).addAll(sources.get(rb));
            }
        }
        Map<Integer, List<Row>> byRoot = new LinkedHashMap<>();
        for (int i = 0; i < rows.size(); i++) {
            byRoot.computeIfAbsent(find(parent, i), k -> new ArrayList<>()).add(rows.get(i));
        }
        return byRoot.values().stream().filter(g -> g.size() > 1).toList();
    }

    private static int find(int[] parent, int i) {
        while (parent[i] != i) {
            parent[i] = parent[parent[i]];
            i = parent[i];
        }
        return i;
    }
}
