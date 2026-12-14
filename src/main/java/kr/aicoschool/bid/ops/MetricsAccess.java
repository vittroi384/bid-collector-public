package kr.aicoschool.bid.ops;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.function.Supplier;

/**
 * /actuator/prometheus 를 볼 수 있는 경우(셋 중 하나):
 * 1. 이 컴퓨터 안에서 바로 부름(127.0.0.1·::1) — 단, 프록시를 거친 요청(X-Forwarded-For·Forwarded 머리)은 아님.
 *    같은 서버의 nginx 가 바깥 요청을 넘기면 주소가 127.0.0.1 로 보이기 때문
 * 2. 관리자로 로그인
 * 3. 수집기(VictoriaMetrics)가 Authorization: Bearer <BID_METRICS_TOKEN> 을 보냄. 토큰을 안 정하면 이 길은 닫힘.
 *    도커 안의 수집기는 호스트에 127.0.0.1 로 닿지 않을 수 있어서(리눅스 도커는 172.17.0.1 등) 둔다
 */
@Component
public class MetricsAccess implements AuthorizationManager<RequestAuthorizationContext> {

    private final byte[] token;

    public MetricsAccess(@Value("${bid.metrics.token:}") String token) {
        this.token = token == null || token.isBlank() ? null : token.strip().getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public AuthorizationDecision authorize(Supplier<? extends Authentication> auth, RequestAuthorizationContext ctx) {
        HttpServletRequest req = ctx.getRequest();
        return new AuthorizationDecision(localDirect(req) || admin(auth.get()) || tokenMatches(req));
    }

    static boolean localDirect(HttpServletRequest req) {
        if (req.getHeader("X-Forwarded-For") != null || req.getHeader("Forwarded") != null) {
            return false;
        }
        try {
            return InetAddress.getByName(req.getRemoteAddr()).isLoopbackAddress();
        } catch (UnknownHostException e) {
            return false;
        }
    }

    private static boolean admin(Authentication a) {
        return a != null && a.isAuthenticated() && a.getAuthorities().stream().anyMatch(g -> "ROLE_ADMIN".equals(g.getAuthority()));
    }

    private boolean tokenMatches(HttpServletRequest req) {
        String h = req.getHeader("Authorization");
        if (token == null || h == null || !h.startsWith("Bearer ")) {
            return false;
        }
        // 글자를 하나씩 비교해 걸린 시간으로 토큰을 짐작하지 못하게
        return MessageDigest.isEqual(token, h.substring("Bearer ".length()).strip().getBytes(StandardCharsets.UTF_8));
    }
}
