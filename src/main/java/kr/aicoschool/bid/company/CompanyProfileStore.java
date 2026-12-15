package kr.aicoschool.bid.company;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Array;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;

@Repository
public class CompanyProfileStore {

    private final JdbcTemplate jdbc;

    public CompanyProfileStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public CompanyProfile get() {
        List<CompanyProfile> rows = jdbc.query("""
                select c.licenses, c.regions, c.checklist_template, c.report_recipients, c.daily_report, c.monthly_report,
                       u.display_name, c.updated_at
                from company_profile c left join app_user u on u.id = c.updated_by where c.id = 1""",
                (rs, i) -> new CompanyProfile(strings(rs.getArray(1)), strings(rs.getArray(2)), strings(rs.getArray(3)),
                        strings(rs.getArray(4)), rs.getBoolean(5), rs.getBoolean(6), rs.getString(7),
                        rs.getTimestamp(8) == null ? null : rs.getTimestamp(8).toInstant()));
        return rows.isEmpty() ? CompanyProfile.empty() : rows.getFirst();
    }

    public void save(CompanyProfile p, long userId, Instant now) {
        jdbc.update("""
                insert into company_profile (id, licenses, regions, checklist_template, report_recipients, daily_report, monthly_report, updated_by, updated_at)
                values (1, ?, ?, ?, ?, ?, ?, ?, ?)
                on conflict (id) do update set licenses = excluded.licenses, regions = excluded.regions,
                    checklist_template = excluded.checklist_template, report_recipients = excluded.report_recipients,
                    daily_report = excluded.daily_report, monthly_report = excluded.monthly_report,
                    updated_by = excluded.updated_by, updated_at = excluded.updated_at""",
                ps -> {
                    var c = ps.getConnection();
                    ps.setArray(1, c.createArrayOf("text", p.licenses().toArray()));
                    ps.setArray(2, c.createArrayOf("text", p.regions().toArray()));
                    ps.setArray(3, c.createArrayOf("text", p.checklistTemplate().toArray()));
                    ps.setArray(4, c.createArrayOf("text", p.reportRecipients().toArray()));
                    ps.setBoolean(5, p.dailyReport());
                    ps.setBoolean(6, p.monthlyReport());
                    ps.setLong(7, userId);
                    ps.setTimestamp(8, Timestamp.from(now));
                });
    }

    static List<String> strings(Array a) throws SQLException {
        return a == null ? List.of() : Arrays.stream((Object[]) a.getArray()).map(String::valueOf).toList();
    }
}
