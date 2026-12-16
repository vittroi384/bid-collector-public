package kr.aicoschool.bid.ai;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** ai_usage 표: AI 호출 한 번마다 한 줄(토큰·추정 금액·성공 여부). */
@Repository
public class AiUsageStore {

    /** 목적·성공 여부별 누적(지표용). */
    public record Totals(String purpose, boolean ok, long calls, long inputTokens, long outputTokens,
                         long cacheReadTokens, long cacheWriteTokens, double costUsd) {
    }

    private final JdbcTemplate jdbc;

    public AiUsageStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void add(Instant at, String purpose, String model, Long noticeId, long in, long out, long cacheRead,
                    long cacheWrite, double cost, boolean ok, String error) {
        jdbc.update("""
                insert into ai_usage (at, purpose, model, notice_id, input_tokens, output_tokens, cache_read_tokens,
                                      cache_write_tokens, cost_usd, ok, error)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                Timestamp.from(at), purpose, model, noticeId, in, out, cacheRead, cacheWrite, cost, ok,
                error == null ? null : error.length() > 500 ? error.substring(0, 500) : error);
    }

    public double costSince(Instant from) {
        Double v = jdbc.queryForObject("select coalesce(sum(cost_usd), 0) from ai_usage where at >= ?", Double.class,
                Timestamp.from(from));
        return v == null ? 0 : v;
    }

    public long callsSince(String purpose, Instant from) {
        Long v = jdbc.queryForObject("select count(*) from ai_usage where purpose = ? and ok and at >= ?", Long.class,
                purpose, Timestamp.from(from));
        return v == null ? 0 : v;
    }

    public List<Totals> totals() {
        return jdbc.query("""
                select purpose, ok, count(*), sum(input_tokens), sum(output_tokens), sum(cache_read_tokens),
                       sum(cache_write_tokens), sum(cost_usd)
                from ai_usage group by purpose, ok""",
                (rs, i) -> new Totals(rs.getString(1), rs.getBoolean(2), rs.getLong(3), rs.getLong(4), rs.getLong(5),
                        rs.getLong(6), rs.getLong(7), rs.getDouble(8)));
    }
}
