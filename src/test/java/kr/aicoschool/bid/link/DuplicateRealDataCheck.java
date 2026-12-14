package kr.aicoschool.bid.link;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 실제로 모은 공고(로컬 실데이터 DB)로 같은 공고 묶기 결과를 본다. 읽기만 한다.
 * BID_REAL_DB_URL(예: jdbc:postgresql://127.0.0.1:54330/bid), BID_REAL_DB_USER, BID_REAL_DB_PASSWORD 가 있을 때만 돈다.
 * ./gradlew liveCheck --tests '*DuplicateRealDataCheck' → build/dup-report.md
 */
@Tag("live")
class DuplicateRealDataCheck {

    @Test
    void 실데이터_묶음_보고() throws Exception {
        String url = System.getenv("BID_REAL_DB_URL");
        Assumptions.assumeTrue(url != null && !url.isBlank(), "BID_REAL_DB_URL 없음");
        List<DuplicateGroups.Row> rows = new ArrayList<>();
        try (Connection c = DriverManager.getConnection(url, System.getenv("BID_REAL_DB_USER"), System.getenv("BID_REAL_DB_PASSWORD"))) {
            c.setReadOnly(true);
            ResultSet rs = c.createStatement().executeQuery("""
                    select id, source, title, organization, demand_org, deadline_at, amount is not null, detail_url is not null
                    from notice where source not in ('G2B_PRESPEC', 'G2B_AWARD') order by id""");
            while (rs.next()) {
                Timestamp d = rs.getTimestamp(6);
                rows.add(new DuplicateGroups.Row(new DuplicateRules.Item(rs.getLong(1), rs.getString(2), rs.getString(3),
                        rs.getString(4), rs.getString(5), d == null ? null : d.toInstant()), rs.getBoolean(7), rs.getBoolean(8)));
            }
        }
        long t = System.currentTimeMillis();
        List<List<DuplicateGroups.Row>> groups = DuplicateGroups.group(rows);
        long ms = System.currentTimeMillis() - t;
        StringBuilder sb = new StringBuilder("# 같은 공고 묶기 실데이터 결과\n\n");
        sb.append("대상 ").append(rows.size()).append("건, 묶음 ").append(groups.size()).append("개 (")
                .append(groups.stream().mapToInt(List::size).sum()).append("건), 계산 ").append(ms).append("ms\n\n");
        for (List<DuplicateGroups.Row> g : groups) {
            sb.append("- 묶음\n");
            g.stream().sorted(Comparator.comparing(r -> r.item().source())).forEach(r -> sb.append("  - ")
                    .append(r.item().id()).append(" ").append(r.item().source()).append(" | ").append(r.item().title())
                    .append(" | ").append(r.item().organization()).append(" / ").append(r.item().demandOrg())
                    .append(" | ").append(r.item().deadline()).append("\n"));
        }
        Path out = Path.of(System.getProperty("user.dir"), System.getenv().getOrDefault("BID_BUILD_DIR", "build"), "dup-report.md");
        Files.writeString(out, sb.toString());
        System.out.println(sb);
    }
}
