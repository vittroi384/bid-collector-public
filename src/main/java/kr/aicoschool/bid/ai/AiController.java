package kr.aicoschool.bid.ai;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import kr.aicoschool.bid.user.UserService;
import kr.aicoschool.bid.web.ApiError;

/**
 * AI 판정·서식 초안 화면용 API. 키가 없으면 status.enabled = false 이고 나머지 버튼은 503.
 */
@RestController
public class AiController {

    public record Judge(String verdict, Integer score, String reason, List<String> fit, List<String> risks, String docName,
                        Instant judgedAt, boolean screenPass, String screenReason, Instant screenedAt) {
    }

    public record NoticeAi(boolean enabled, boolean draftReady, Judge judge, AiDraftService.View draft) {
    }

    public record ContextBody(String text) {
    }

    private final AiService ai;
    private final AiJudgeService judges;
    private final AiDraftService drafts;
    private final AiContext context;
    private final UserService users;
    private final JdbcTemplate jdbc;

    public AiController(AiService ai, AiJudgeService judges, AiDraftService drafts, AiContext context, UserService users,
                        JdbcTemplate jdbc) {
        this.ai = ai;
        this.judges = judges;
        this.drafts = drafts;
        this.context = context;
        this.users = users;
        this.jdbc = jdbc;
    }

    @GetMapping("/api/ai/status")
    public AiService.Status status() {
        return ai.status();
    }

    @GetMapping("/api/ai/context")
    public ContextBody getContext() {
        return new ContextBody(context.about());
    }

    @PutMapping("/api/ai/context")
    @PreAuthorize("hasRole('ADMIN')")
    public ContextBody saveContext(@RequestBody ContextBody body) {
        String t = body == null || body.text() == null ? "" : body.text();
        if (t.length() > 20_000) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "2만 자까지 적을 수 있어요");
        }
        context.saveAbout(t);
        return getContext();
    }

    @GetMapping("/api/notices/{id}/ai")
    public NoticeAi notice(@PathVariable long id) {
        Judge j = jdbc.query("""
                select verdict, score, reason, fit, risks, doc_name, judged_at, screen_pass, screen_reason, screened_at
                from notice_ai where notice_id = ?""",
                (rs, i) -> new Judge(rs.getString(1), rs.getObject(2) == null ? null : rs.getInt(2), rs.getString(3),
                        strings(rs.getArray(4)), strings(rs.getArray(5)), rs.getString(6),
                        rs.getTimestamp(7) == null ? null : rs.getTimestamp(7).toInstant(), rs.getBoolean(8), rs.getString(9),
                        rs.getTimestamp(10).toInstant()), id).stream().findFirst().orElse(null);
        boolean on = ai.enabled();
        return new NoticeAi(on, on && ai.status().hwpTool(), j, drafts.latest(id));
    }

    @PostMapping("/api/notices/{id}/ai/judge")
    public NoticeAi judge(@PathVariable long id) {
        guard();
        try {
            judges.judge(id);
        } catch (AiException e) {
            throw new ApiError(HttpStatus.BAD_GATEWAY, e.getMessage());
        }
        return notice(id);
    }

    @PostMapping("/api/notices/{id}/ai/draft")
    public NoticeAi draft(@PathVariable long id, Authentication auth) {
        guard();
        try {
            drafts.request(id, users.current(auth).getId());
        } catch (AiException e) {
            throw new ApiError(HttpStatus.UNPROCESSABLE_ENTITY, e.getMessage());
        }
        return notice(id);
    }

    @GetMapping("/api/ai/drafts/{draftId}/file")
    public ResponseEntity<byte[]> file(@PathVariable long draftId) {
        Object[] f = drafts.file(draftId);
        if (f == null) {
            throw new ApiError(HttpStatus.NOT_FOUND, "다 만든 초안이 없어요");
        }
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename((String) f[0], StandardCharsets.UTF_8).build().toString())
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body((byte[]) f[1]);
    }

    private void guard() {
        if (!ai.enabled()) {
            throw new ApiError(HttpStatus.SERVICE_UNAVAILABLE, "AI 키가 아직 없어요. 관리자가 서버 설정(BID_ANTHROPIC_API_KEY)에 넣어야 해요");
        }
    }

    private static List<String> strings(java.sql.Array a) throws java.sql.SQLException {
        return a == null ? List.of() : java.util.Arrays.stream((Object[]) a.getArray()).map(String::valueOf).toList();
    }
}
