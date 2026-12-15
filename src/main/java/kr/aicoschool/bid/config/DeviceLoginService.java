package kr.aicoschool.bid.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.web.authentication.rememberme.InvalidCookieException;
import org.springframework.security.web.authentication.rememberme.PersistentRememberMeToken;
import org.springframework.security.web.authentication.rememberme.PersistentTokenBasedRememberMeServices;
import org.springframework.security.web.authentication.rememberme.PersistentTokenRepository;
import org.springframework.security.web.authentication.rememberme.RememberMeAuthenticationException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.Date;

/**
 * 기기에 로그인 유지. 로그인 때 "이 기기에서 로그인 유지"를 켜면 쿠키(series:token)를 주고 DB(persistent_logins)에 적는다.
 * 세션이 끝나도(30분 쉼·배포로 재시작) 쿠키로 다시 로그인된다. 쓸 때마다 기한이 다시 늘어난다(마지막으로 쓴 날부터 VALIDITY).
 * 스프링 기본과 다른 점 두 가지:
 * - 쓸 때마다 token 을 바꾸지 않는다. 화면이 요청을 동시에 여러 개 보내면 기본 방식은 이를 도난으로 보고 그 사람의 기기를 모두 끊는다.
 * - 로그아웃은 이 기기 것만 지운다(기본은 그 사람의 모든 기기).
 */
public class DeviceLoginService extends PersistentTokenBasedRememberMeServices {

    public static final int VALIDITY_SECONDS = 365 * 24 * 60 * 60;

    private final PersistentTokenRepository tokens;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public DeviceLoginService(String key, UserDetailsService users, PersistentTokenRepository tokens, JdbcTemplate jdbc, Clock clock) {
        super(key, users, tokens);
        this.tokens = tokens;
        this.jdbc = jdbc;
        this.clock = clock;
        setTokenValiditySeconds(VALIDITY_SECONDS);
    }

    @Override
    protected UserDetails processAutoLoginCookie(String[] cookie, HttpServletRequest req, HttpServletResponse res) {
        if (cookie.length != 2) {
            throw new InvalidCookieException("쿠키 모양이 다름");
        }
        PersistentRememberMeToken t = tokens.getTokenForSeries(cookie[0]);
        if (t == null || !MessageDigest.isEqual(t.getTokenValue().getBytes(StandardCharsets.UTF_8), cookie[1].getBytes(StandardCharsets.UTF_8))) {
            throw new RememberMeAuthenticationException("없는 기기 로그인");
        }
        Date now = Date.from(clock.instant());
        if (t.getDate().getTime() + VALIDITY_SECONDS * 1000L < now.getTime()) {
            throw new RememberMeAuthenticationException("기한 지남");
        }
        tokens.updateToken(t.getSeries(), t.getTokenValue(), now);
        setCookie(cookie, VALIDITY_SECONDS, req, res);
        return getUserDetailsService().loadUserByUsername(t.getUsername());
    }

    @Override
    public void logout(HttpServletRequest req, HttpServletResponse res, Authentication auth) {
        String value = extractRememberMeCookie(req);
        if (value != null && !value.isEmpty()) {
            try {
                jdbc.update("delete from persistent_logins where series = ?", decodeCookie(value)[0]);
            } catch (InvalidCookieException ignored) {
                // 모양이 깨진 쿠키는 지우기만
            }
        }
        cancelCookie(req, res);
    }
}
