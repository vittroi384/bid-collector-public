package kr.aicoschool.bid.audit;

import kr.aicoschool.bid.user.AppUser;
import kr.aicoschool.bid.user.AppUserRepository;
import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.RememberMeAuthenticationToken;
import org.springframework.security.authentication.event.AbstractAuthenticationFailureEvent;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.stereotype.Component;

/** 로그인 성공·실패를 활동 기록에. Spring Security 가 아이디·비밀번호 확인 때마다 내는 사건을 듣는다. */
@Component
public class LoginAuditListener {

    private final AuditService audit;
    private final AppUserRepository users;

    public LoginAuditListener(AuditService audit, AppUserRepository users) {
        this.audit = audit;
        this.users = users;
    }

    @EventListener
    public void success(AuthenticationSuccessEvent e) {
        if (e.getAuthentication() instanceof RememberMeAuthenticationToken) {
            return;  // 기기에 유지된 로그인이 세션을 다시 여는 건 기록 안 함(30분마다 쌓임)
        }
        String name = e.getAuthentication().getName();
        Long id = users.findByUsername(AppUser.normalize(name)).map(AppUser::getId).orElse(null);
        audit.record(id, name, AuditAction.LOGIN, null, null);
    }

    @EventListener
    public void failure(AbstractAuthenticationFailureEvent e) {
        String name = e.getAuthentication().getName();
        Long id = name == null || name.isBlank() ? null
                : users.findByUsername(AppUser.normalize(name)).map(AppUser::getId).orElse(null);
        String why = e.getException() instanceof DisabledException ? "꺼진 계정" : "아이디나 비밀번호가 틀림";
        audit.record(id, name, AuditAction.LOGIN_FAILED, null, why);
    }
}
