package kr.aicoschool.bid.audit;

import kr.aicoschool.bid.user.AppUser;
import kr.aicoschool.bid.user.UserService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 화면(브라우저)에서 난 자바스크립트 오류를 활동 기록에 "화면 오류"로 남긴다(12-15).
 * 사용자가 말해 주지 않아도 어느 기기·화면에서 깨졌는지 관리자가 볼 수 있게. 외부 서비스로 보내지 않는다.
 * 같은 사람이 한 시간에 {@value #PER_HOUR}건 넘게 보내면 버린다(오류가 반복돼 기록이 넘치지 않게).
 */
@RestController
@RequestMapping("/api/client-errors")
public class ClientErrorController {

    private static final Logger log = LoggerFactory.getLogger(ClientErrorController.class);
    static final int PER_HOUR = 20;

    public record Report(String message, String source, Integer line, Integer col, String stack, String page, String viewport, String agent) {
    }

    private record Window(long hour, int count) {
    }

    private final AuditService audit;
    private final UserService users;
    private final Clock clock;
    private final Map<Long, Window> counts = new ConcurrentHashMap<>();

    public ClientErrorController(AuditService audit, UserService users, Clock clock) {
        this.audit = audit;
        this.users = users;
        this.clock = clock;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void report(@RequestBody Report r, Authentication auth) {
        AppUser me = users.current(auth);
        long hour = clock.millis() / 3_600_000L;
        Window w = counts.merge(me.getId(), new Window(hour, 1),
                (old, one) -> old.hour() == hour ? new Window(hour, old.count() + 1) : one);
        if (w.count() > PER_HOUR) {
            return;
        }
        String where = String.join(" · ", nz(r.page(), "-"), nz(r.viewport(), "-"), device(r.agent()));
        String what = nz(r.message(), "(내용 없음)")
                + (r.source() == null ? "" : " @ " + tail(r.source()) + ":" + r.line() + ":" + r.col())
                + (r.stack() == null ? "" : "\n" + r.stack());
        log.warn("화면 오류 {} [{}] {}", me.getUsername(), where, r.message());
        audit.record(me, AuditAction.CLIENT_ERROR, where, what);
    }

    private static String find(String ua, String regex, String label) {
        var m = java.util.regex.Pattern.compile(regex).matcher(ua);
        return m.find() ? label + m.group(1) : "";
    }

    private static String nz(String s, String dflt) {
        return s == null || s.isBlank() ? dflt : s.strip();
    }

    /** 긴 주소는 파일 이름만 */
    static String tail(String src) {
        int q = src.indexOf('?');
        String s = q < 0 ? src : src.substring(0, q);
        return s.substring(s.lastIndexOf('/') + 1);
    }

    /** 브라우저 정보에서 기기·브라우저만 짧게: "Android 14; SM-F946N · Chrome 131" */
    static String device(String ua) {
        if (ua == null || ua.isBlank()) {
            return "기기 정보 없음";
        }
        String os = "";
        int a = ua.indexOf('(');
        int b = ua.indexOf(')', a + 1);
        if (a >= 0 && b > a) {
            os = ua.substring(a + 1, b).replace("Linux; ", "").replace("; K", "");
        }
        String browser = find(ua, "SamsungBrowser/(\\d+)", "삼성 인터넷 ");
        if (browser.isEmpty()) {
            browser = find(ua, "Edg/(\\d+)", "Edge ");
        }
        if (browser.isEmpty()) {
            browser = find(ua, "Firefox/(\\d+)", "Firefox ");
        }
        if (browser.isEmpty()) {
            browser = find(ua, "Chrome/(\\d+)", "Chrome ");
        }
        if (browser.isEmpty()) {
            browser = find(ua, "Version/(\\d+)[^ ]* (?:Mobile/\\S+ )?Safari", "Safari ");
        }
        return (os + (browser.isEmpty() ? "" : " · " + browser)).strip();
    }
}
