package kr.aicoschool.bid.audit;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import kr.aicoschool.bid.deal.DealStatus;
import kr.aicoschool.bid.user.AppUser;
import kr.aicoschool.bid.user.AppUserRepository;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingRequestWrapper;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 바꾸는 요청(딜·메모·키워드·사용자·지금 수집)이 성공하면(2xx) 활동 기록을 남긴다.
 * 컨트롤러마다 기록 코드를 넣지 않고 여기 표(ROUTES) 하나에서 본다 → 무엇을 기록하는지 한곳에서 보인다.
 * 로그인은 LoginAuditListener, 엑셀 내보내기는 ExportController 가 직접 남긴다.
 * 요청 본문은 다시 읽을 수 있게 담아 두되(64KB까지), 비밀번호는 절대 기록하지 않는다.
 */
@Component
public class AuditFilter extends OncePerRequestFilter {

    private record Route(String method, Pattern path, AuditAction action) {
    }

    private static final List<Route> ROUTES = List.of(
            new Route("POST", Pattern.compile("^/api/notices/(\\d+)/deal$"), AuditAction.DEAL_CREATE),
            new Route("DELETE", Pattern.compile("^/api/notices/(\\d+)/deal$"), AuditAction.DEAL_DELETE),
            new Route("POST", Pattern.compile("^/api/deals/(\\d+)/status$"), AuditAction.DEAL_STATUS),
            new Route("PUT", Pattern.compile("^/api/deals/(\\d+)$"), AuditAction.DEAL_EDIT),
            new Route("POST", Pattern.compile("^/api/deals/(\\d+)/notes$"), AuditAction.NOTE_ADD),
            new Route("POST", Pattern.compile("^/api/keywords$"), AuditAction.KEYWORD_ADD),
            new Route("DELETE", Pattern.compile("^/api/keywords/(\\d+)$"), AuditAction.KEYWORD_DELETE),
            new Route("POST", Pattern.compile("^/api/keywords/reapply$"), AuditAction.KEYWORD_REAPPLY),
            new Route("POST", Pattern.compile("^/api/users$"), AuditAction.USER_CREATE),
            new Route("PATCH", Pattern.compile("^/api/users/(\\d+)$"), AuditAction.USER_UPDATE),
            new Route("POST", Pattern.compile("^/api/collect/run$"), AuditAction.COLLECT_RUN),
            new Route("PUT", Pattern.compile("^/api/company$"), AuditAction.COMPANY_UPDATE),
            new Route("POST", Pattern.compile("^/api/reports/(?:daily|monthly)/send$"), AuditAction.REPORT_SEND),
            new Route("POST", Pattern.compile("^/api/notices/(\\d+)/hide$"), AuditAction.NOTICE_HIDE),
            new Route("DELETE", Pattern.compile("^/api/notices/(\\d+)/hide$"), AuditAction.NOTICE_UNHIDE));

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int BODY_LIMIT = 64 * 1024;

    private final AuditService audit;
    private final AppUserRepository users;
    private final JdbcTemplate jdbc;

    public AuditFilter(AuditService audit, AppUserRepository users, JdbcTemplate jdbc) {
        this.audit = audit;
        this.users = users;
        this.jdbc = jdbc;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest req) {
        return route(req) == null;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        Route r = route(req);
        Matcher m = r.path().matcher(path(req));
        long id = m.matches() && m.groupCount() > 0 ? Long.parseLong(m.group(1)) : 0;
        // 지우기는 지운 뒤엔 이름을 알 수 없으니 먼저 읽어 둔다
        String before = r.action() == AuditAction.KEYWORD_DELETE ? keywordName(id) : null;

        ContentCachingRequestWrapper wrapped = new ContentCachingRequestWrapper(req, BODY_LIMIT);
        chain.doFilter(wrapped, res);

        if (res.getStatus() < 200 || res.getStatus() >= 300) {
            return;
        }
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            AppUser actor = auth == null ? null : users.findByUsername(AppUser.normalize(auth.getName())).orElse(null);
            JsonNode body = body(wrapped);
            String[] td = describe(r.action(), id, body, before);
            audit.record(actor, r.action(), td[0], td[1]);
        } catch (RuntimeException e) {
            logger.warn("활동 기록을 만들지 못했어요: " + e.getMessage());
        }
    }

    /** {대상, 내용} */
    private String[] describe(AuditAction action, long id, JsonNode body, String before) {
        return switch (action) {
            case DEAL_CREATE, DEAL_DELETE, NOTICE_HIDE, NOTICE_UNHIDE -> new String[]{noticeTitle(id), null};
            case REPORT_SEND -> new String[]{"보고 메일(받는 사람: 회사 정보)", null};
            case DEAL_STATUS -> new String[]{dealTitle(id), lastMove(id)};
            case DEAL_EDIT -> new String[]{dealTitle(id), dealFields(id)};
            case NOTE_ADD -> new String[]{dealTitle(id), str(body, "body")};
            case KEYWORD_ADD -> new String[]{str(body, "word"), keywordKind(body)};
            case KEYWORD_DELETE -> new String[]{before, null};
            case USER_CREATE -> new String[]{str(body, "displayName") + " (" + str(body, "username") + ")",
                    "역할: " + ("ADMIN".equals(str(body, "role")) ? "관리자" : "영업팀")};
            case USER_UPDATE -> new String[]{userName(id), userChanges(body)};
            default -> new String[]{null, null};
        };
    }

    private String lastMove(long dealId) {
        return one("select from_status, to_status from deal_status_history where deal_id = ? order by changed_at desc, id desc limit 1",
                rs -> {
                    String from = rs.getString(1);
                    String to = DealStatus.valueOf(rs.getString(2)).label();
                    return from == null ? to : DealStatus.valueOf(from).label() + " → " + to;
                }, dealId);
    }

    private String dealFields(long dealId) {
        return one("select u.display_name, d.bid_amount, d.due_date from deal d left join app_user u on u.id = d.assignee_id where d.id = ?",
                rs -> "담당 " + (rs.getString(1) == null ? "없음" : rs.getString(1))
                        + " · 써 낸 금액 " + (rs.getObject(2) == null ? "없음" : String.format("%,d원", rs.getLong(2)))
                        + " · 우리 마감 " + (rs.getObject(3) == null ? "없음" : rs.getString(3)), dealId);
    }

    private static String userChanges(JsonNode body) {
        List<String> out = new ArrayList<>();
        if (body != null && body.hasNonNull("active")) {
            out.add(body.get("active").asBoolean() ? "계정 켬" : "계정 끔");
        }
        String role = str(body, "role");
        if (role != null) {
            out.add("역할 " + ("ADMIN".equals(role) ? "관리자" : "영업팀"));
        }
        String name = str(body, "displayName");
        if (name != null && !name.isBlank()) {
            out.add("이름 " + name);
        }
        if (str(body, "password") != null && !str(body, "password").isEmpty()) {
            out.add("비밀번호 바꿈");   // 값은 남기지 않는다
        }
        return String.join(" · ", out);
    }

    private static String keywordKind(JsonNode body) {
        return "CATEGORY".equals(str(body, "kind")) ? "분야: " + str(body, "category") : "제외 키워드";
    }

    private String noticeTitle(long id) {
        return one("select title from notice where id = ?", rs -> rs.getString(1), id);
    }

    private String dealTitle(long dealId) {
        return one("select n.title from deal d join notice n on n.id = d.notice_id where d.id = ?", rs -> rs.getString(1), dealId);
    }

    private String userName(long id) {
        return one("select display_name || ' (' || username || ')' from app_user where id = ?", rs -> rs.getString(1), id);
    }

    private String keywordName(long id) {
        try {
            return one("select coalesce(category || ': ', '') || word from keyword_rule where id = ?", rs -> rs.getString(1), id);
        } catch (RuntimeException e) {
            return null;
        }
    }

    @FunctionalInterface
    private interface Col {
        String read(java.sql.ResultSet rs) throws java.sql.SQLException;
    }

    private String one(String sql, Col col, Object... args) {
        try {
            return jdbc.queryForObject(sql, (rs, i) -> col.read(rs), args);
        } catch (EmptyResultDataAccessException e) {
            return null;
        }
    }

    private static JsonNode body(ContentCachingRequestWrapper req) {
        byte[] b = req.getContentAsByteArray();
        if (b.length == 0) {
            return null;
        }
        try {
            return JSON.readTree(new String(b, StandardCharsets.UTF_8));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String str(JsonNode body, String key) {
        JsonNode v = body == null ? null : body.get(key);
        return v == null || v.isNull() ? null : v.asString();
    }

    private static Route route(HttpServletRequest req) {
        String p = path(req);
        for (Route r : ROUTES) {
            if (r.method().equals(req.getMethod()) && r.path().matcher(p).matches()) {
                return r;
            }
        }
        return null;
    }

    private static String path(HttpServletRequest req) {
        String uri = req.getRequestURI();
        String ctx = req.getContextPath();
        return ctx != null && !ctx.isEmpty() && uri.startsWith(ctx) ? uri.substring(ctx.length()) : uri;
    }
}
