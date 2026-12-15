package kr.aicoschool.bid.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.web.authentication.rememberme.JdbcTokenRepositoryImpl;
import org.springframework.security.web.authentication.rememberme.PersistentTokenRepository;

import javax.sql.DataSource;
import java.io.IOException;
import java.time.Clock;
import java.util.UUID;
import java.nio.charset.StandardCharsets;

/**
 * 세션 로그인.
 * - 화면(HTML)은 로그인 안 했으면 /login.html 로 보낸다. /api/** 는 401 만 준다(화면 JS 가 로그인으로 보냄).
 * - 로그인·로그아웃은 화면 JS 가 fetch 로 부른다: 성공 204, 실패 401 + 해요체 메시지.
 * - CSRF 는 켠다. 토큰은 XSRF-TOKEN 쿠키(JS 가 읽음) → 요청 헤더 X-XSRF-TOKEN 으로 돌려보낸다.
 * - 관리자 전용 API 는 컨트롤러의 @PreAuthorize 로 막는다.
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    SecurityFilterChain filterChain(HttpSecurity http, kr.aicoschool.bid.ops.MetricsAccess metricsAccess,
                                    DeviceLoginService deviceLogin) throws Exception {
        RequestMatcher apiPath = PathPatternRequestMatcher.withDefaults().matcher("/api/**");
        AuthenticationEntryPoint apiEntry = new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED);
        AuthenticationEntryPoint loginEntry = new LoginUrlAuthenticationEntryPoint("/login.html");
        http.authorizeHttpRequests(a -> a
                        .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        // 지표: 이 컴퓨터 안·관리자·수집기 토큰만(ops.MetricsAccess)
                        .requestMatchers("/actuator/prometheus").access(metricsAccess)
                        .requestMatchers("/login.html", "/login", "/css/**", "/js/**", "/vendor/**", "/favicon.svg", "/error").permitAll()
                        .anyRequest().authenticated())
                .formLogin(f -> f
                        .loginPage("/login.html")
                        .loginProcessingUrl("/login")
                        .successHandler((req, res, auth) -> res.setStatus(HttpStatus.NO_CONTENT.value()))
                        .failureHandler((req, res, e) -> {
                            res.setStatus(HttpStatus.UNAUTHORIZED.value());
                            res.setContentType(MediaType.APPLICATION_JSON_VALUE);
                            res.setCharacterEncoding(StandardCharsets.UTF_8.name());
                            String msg = e instanceof org.springframework.security.authentication.DisabledException
                                    ? "사용이 멈춘 계정이에요. 관리자에게 물어봐 주세요"
                                    : "아이디나 비밀번호가 맞지 않아요";
                            res.getWriter().write("{\"message\":\"" + msg + "\"}");
                        }))
                .logout(l -> l
                        .logoutUrl("/logout")
                        .logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT)))
                // 로그인 화면의 "이 기기에서 로그인 유지"(remember-me=on) → DeviceLoginService
                .rememberMe(r -> r.rememberMeServices(deviceLogin))
                .csrf(c -> c.spa())
                // 토큰은 늦게 만들어져 쿠키가 안 써질 수 있다 → 요청마다 한 번 읽어 XSRF-TOKEN 쿠키가 늘 있게
                .addFilterAfter(new CsrfCookieFilter(), CsrfFilter.class)
                // Accept 헤더와 상관없이 경로로 정한다: /api 는 401, 화면은 로그인으로
                .exceptionHandling(e -> e.authenticationEntryPoint((req, res, ex) ->
                        (apiPath.matches(req) ? apiEntry : loginEntry).commence(req, res, ex)))
                .headers(h -> h.contentSecurityPolicy(csp -> csp.policyDirectives(
                        "default-src 'self'; img-src 'self' data:; style-src 'self' 'unsafe-inline'; "
                                + "script-src 'self'; object-src 'none'; base-uri 'self'; frame-ancestors 'none'")));
        return http.build();
    }

    static final class CsrfCookieFilter extends OncePerRequestFilter {
        @Override
        protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
                throws ServletException, IOException {
            CsrfToken token = (CsrfToken) req.getAttribute(CsrfToken.class.getName());
            if (token != null) {
                token.getToken();
            }
            chain.doFilter(req, res);
        }
    }

    @Bean
    PersistentTokenRepository deviceLoginTokens(DataSource dataSource) {
        JdbcTokenRepositoryImpl repo = new JdbcTokenRepositoryImpl();
        repo.setDataSource(dataSource);
        return repo;
    }

    /** 키는 이 앱 안에서만 쓰여(쿠키에 안 들어감) 켤 때마다 새로 만들어도 된다. */
    @Bean
    DeviceLoginService deviceLogin(UserDetailsService users, PersistentTokenRepository tokens, JdbcTemplate jdbc, Clock clock) {
        return new DeviceLoginService(UUID.randomUUID().toString(), users, tokens, jdbc, clock);
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }
}
