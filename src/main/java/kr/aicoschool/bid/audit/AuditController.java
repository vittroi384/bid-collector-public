package kr.aicoschool.bid.audit;

import kr.aicoschool.bid.config.BidProperties;
import kr.aicoschool.bid.web.ApiError;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/** 관리자 "활동 기록" 화면: 사람·종류·기간·검색어로 거르기, 최신 순. */
@RestController
@RequestMapping("/api/audit")
@PreAuthorize("hasRole('ADMIN')")
public class AuditController {

    public record Option(String value, String label) {
    }

    public record Entry(long id, Instant at, Long userId, String username, String displayName, AuditAction action,
                        String actionLabel, String target, String detail) {
    }

    public record Page(List<Entry> items, long total, int page, int size) {
    }

    private final NamedParameterJdbcTemplate jdbc;
    private final ZoneId zone;

    public AuditController(NamedParameterJdbcTemplate jdbc, BidProperties props) {
        this.jdbc = jdbc;
        this.zone = props.zone();
    }

    @GetMapping("/actions")
    public List<Option> actions() {
        return Arrays.stream(AuditAction.values()).map(a -> new Option(a.name(), a.label())).toList();
    }

    @GetMapping
    public Page list(@RequestParam(required = false) Long userId,
                     @RequestParam(required = false) AuditAction action,
                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                     @RequestParam(required = false) String q,
                     @RequestParam(defaultValue = "0") int page,
                     @RequestParam(defaultValue = "50") int size) {
        if (page < 0 || size < 1 || size > 200) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "쪽 번호나 크기를 다시 확인해 주세요");
        }
        var p = new MapSqlParameterSource();
        List<String> w = new ArrayList<>();
        if (userId != null) {
            w.add("a.user_id = :uid");
            p.addValue("uid", userId);
        }
        if (action != null) {
            w.add("a.action = :action");
            p.addValue("action", action.name());
        }
        if (from != null) {
            w.add("a.at >= :from");
            p.addValue("from", Timestamp.from(from.atStartOfDay(zone).toInstant()));
        }
        if (to != null) {
            w.add("a.at < :to");
            p.addValue("to", Timestamp.from(to.plusDays(1).atStartOfDay(zone).toInstant()));
        }
        if (q != null && !q.isBlank()) {
            w.add("(a.target ilike :q or a.detail ilike :q or a.username ilike :q)");
            p.addValue("q", "%" + q.strip().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%");
        }
        String where = w.isEmpty() ? "" : " where " + String.join(" and ", w);
        long total = Objects.requireNonNull(jdbc.queryForObject("select count(*) from audit_log a" + where, p, Long.class));
        p.addValue("limit", size).addValue("offset", page * size);
        List<Entry> items = jdbc.query("""
                select a.id, a.at, a.user_id, a.username, u.display_name, a.action, a.target, a.detail
                from audit_log a left join app_user u on u.id = a.user_id""" + where
                + " order by a.at desc, a.id desc limit :limit offset :offset", p, (rs, i) -> {
            AuditAction act = AuditAction.valueOf(rs.getString("action"));
            return new Entry(rs.getLong("id"), rs.getTimestamp("at").toInstant(), (Long) rs.getObject("user_id"),
                    rs.getString("username"), rs.getString("display_name"), act, act.label(), rs.getString("target"), rs.getString("detail"));
        });
        return new Page(items, total, page, size);
    }
}
