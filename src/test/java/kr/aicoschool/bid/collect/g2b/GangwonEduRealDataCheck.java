package kr.aicoschool.bid.collect.g2b;

import kr.aicoschool.bid.notice.Tags;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.util.*;

/**
 * 실제로 모은 나라장터·사전규격 공고(로컬 실데이터 DB)에 "강원교육" 규칙을 대 본다. 읽기만 한다.
 * BID_REAL_DB_URL(예: jdbc:postgresql://127.0.0.1:54330/bid), BID_REAL_DB_USER, BID_REAL_DB_PASSWORD 가 있을 때만 돈다.
 * ./gradlew liveCheck --tests '*GangwonEduRealDataCheck' → build/gangwon-edu-report.md
 */
@Tag("live")
class GangwonEduRealDataCheck {

    @Test
    void 실데이터_강원교육_보고() throws Exception {
        String url = System.getenv("BID_REAL_DB_URL");
        Assumptions.assumeTrue(url != null && !url.isBlank(), "BID_REAL_DB_URL 없음");
        JsonMapper json = JsonMapper.builder().build();
        record Hit(String source, String key, String title, String org, String demand, List<String> tags) {
        }
        List<Hit> hits = new ArrayList<>();
        Map<String, Integer> orgs = new TreeMap<>();
        int total = 0;
        try (Connection c = DriverManager.getConnection(url, System.getenv("BID_REAL_DB_USER"), System.getenv("BID_REAL_DB_PASSWORD"))) {
            c.setReadOnly(true);
            ResultSet rs = c.createStatement().executeQuery(
                    "select source, source_key, title, raw from notice where source in ('G2B', 'G2B_PRESPEC') order by id");
            while (rs.next()) {
                total++;
                JsonNode n = json.readTree(rs.getString(4));
                boolean g2b = rs.getString(1).equals("G2B");
                List<String> tags;
                String org;
                String demand;
                if (g2b) {
                    tags = G2bTagRules.tags(n);
                    org = text(n, "ntceInsttNm") + " (" + text(n, "ntceInsttCd") + ")";
                    demand = text(n, "dminsttNm") + " (" + text(n, "dminsttCd") + ")";
                } else {
                    boolean edu = GangwonEdu.matches(text(n, "orderInsttNm"), null) || GangwonEdu.matches(text(n, "rlDminsttNm"), null);
                    tags = edu ? List.of(Tags.GANGWON_EDU) : List.of();
                    org = text(n, "orderInsttNm");
                    demand = text(n, "rlDminsttNm");
                }
                if (tags.contains(Tags.GANGWON_EDU)) {
                    hits.add(new Hit(rs.getString(1), rs.getString(2), rs.getString(3), org, demand, tags));
                    orgs.merge(org, 1, Integer::sum);
                    if (!demand.equals(org)) {
                        orgs.merge(demand, 1, Integer::sum);
                    }
                }
            }
        }
        StringBuilder sb = new StringBuilder("# 강원교육 표시 실데이터 결과\n\n");
        long g2b = hits.stream().filter(h -> h.source().equals("G2B")).count();
        long both = hits.stream().filter(h -> h.tags().contains(Tags.SMALL_CONTRACT)).count();
        sb.append("대상 ").append(total).append("건 → 강원교육 ").append(hits.size()).append("건 (나라장터 ").append(g2b)
                .append(", 사전규격 ").append(hits.size() - g2b).append("), 그중 소액수의도 붙은 것 ").append(both).append("건\n\n");
        sb.append("## 무작위 15건 (seed 20261214)\n\n");
        List<Hit> shuffled = new ArrayList<>(hits);
        Collections.shuffle(shuffled, new Random(20261214));
        for (Hit h : shuffled.subList(0, Math.min(15, shuffled.size()))) {
            sb.append("- ").append(h.source()).append(" ").append(h.key()).append(" | ").append(h.title()).append(" | ")
                    .append(h.org()).append(" / ").append(h.demand()).append(" | ").append(h.tags()).append("\n");
        }
        sb.append("\n## 걸린 기관 전부 (건수)\n\n");
        orgs.forEach((o, n) -> sb.append("- ").append(o).append(" : ").append(n).append("\n"));
        sb.append("\n## 소액수의 + 강원교육\n\n");
        hits.stream().filter(h -> h.tags().contains(Tags.SMALL_CONTRACT)).limit(20).forEach(h -> sb.append("- ").append(h.key())
                .append(" | ").append(h.title()).append(" | ").append(h.org()).append("\n"));
        Path out = Path.of(System.getProperty("user.dir"), System.getenv().getOrDefault("BID_BUILD_DIR", "build"), "gangwon-edu-report.md");
        Files.writeString(out, sb.toString());
        System.out.println(sb);
    }

    private static String text(JsonNode n, String field) {
        JsonNode v = n.path(field);
        return v.isMissingNode() || v.isNull() ? "" : v.asString();
    }
}
