package kr.aicoschool.bid.audit;

import kr.aicoschool.bid.user.AppUser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Clock;

/**
 * 활동 기록 한 줄 남기기. 기록이 실패해도 사용자가 하던 일은 막지 않는다(로그만 남김).
 * 비밀번호 같은 비밀 값은 부르는 쪽에서 넣지 않는다.
 */
@Service
public class AuditService {

    private static final Logger log = LoggerFactory.getLogger(AuditService.class);
    static final int MAX_TEXT = 500;

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public AuditService(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public void record(AppUser actor, AuditAction action, String target, String detail) {
        record(actor == null ? null : actor.getId(), actor == null ? null : actor.getUsername(), action, target, detail);
    }

    public void record(Long userId, String username, AuditAction action, String target, String detail) {
        try {
            jdbc.update("insert into audit_log (at, user_id, username, action, target, detail) values (?, ?, ?, ?, ?, ?)",
                    Timestamp.from(clock.instant()), userId, cut(username, 50), action.name(), cut(target, MAX_TEXT), cut(detail, MAX_TEXT));
        } catch (RuntimeException e) {
            log.warn("활동 기록 실패: {} {}", action, e.getMessage());
        }
    }

    static String cut(String s, int max) {
        if (s == null) {
            return null;
        }
        String t = s.strip();
        return t.length() > max ? t.substring(0, max - 1) + "…" : t;
    }
}
