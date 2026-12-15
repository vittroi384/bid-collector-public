package kr.aicoschool.bid.user;

import kr.aicoschool.bid.web.ApiError;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.authentication.rememberme.PersistentTokenRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;

@Service
public class UserService {

    public static final int MIN_PASSWORD = 8;

    private final AppUserRepository users;
    private final PasswordEncoder encoder;
    private final Clock clock;
    private final PersistentTokenRepository deviceLogins;

    public UserService(AppUserRepository users, PasswordEncoder encoder, Clock clock, PersistentTokenRepository deviceLogins) {
        this.users = users;
        this.encoder = encoder;
        this.clock = clock;
        this.deviceLogins = deviceLogins;
    }

    /** 로그인한 사람. 세션은 있는데 계정이 지워졌거나 막혔으면 401. */
    @Transactional(readOnly = true)
    public AppUser current(Authentication auth) {
        if (auth == null) {
            throw new ApiError(HttpStatus.UNAUTHORIZED, "로그인이 필요해요");
        }
        return users.findByUsername(auth.getName())
                .filter(AppUser::isActive)
                .orElseThrow(() -> new ApiError(HttpStatus.UNAUTHORIZED, "로그인이 필요해요"));
    }

    @Transactional(readOnly = true)
    public List<AppUser> list() {
        return users.findAllByOrderByIdAsc();
    }

    @Transactional
    public AppUser create(String username, String password, String displayName, AppUser.Role role) {
        if (username == null || !username.strip().matches("[A-Za-z0-9._-]{3,50}")) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "아이디는 영문·숫자·._- 로 3~50자예요");
        }
        if (displayName == null || displayName.isBlank() || displayName.strip().length() > 50) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "이름을 50자 안으로 적어 주세요");
        }
        checkPassword(password);
        if (users.findByUsername(AppUser.normalize(username)).isPresent()) {
            throw new ApiError(HttpStatus.CONFLICT, "이미 있는 아이디예요");
        }
        return users.save(new AppUser(username, encoder.encode(password), displayName,
                role == null ? AppUser.Role.MEMBER : role, clock.instant()));
    }

    /** 관리자가 켜기/끄기·역할·이름·비밀번호를 바꾼다. 비운 값은 그대로 둔다. */
    @Transactional
    public AppUser update(long id, Boolean active, AppUser.Role role, String displayName, String password, AppUser actor) {
        AppUser u = users.findById(id).orElseThrow(() -> new ApiError(HttpStatus.NOT_FOUND, "없는 사용자예요"));
        boolean self = u.getId().equals(actor.getId());
        if (self && (Boolean.FALSE.equals(active) || role == AppUser.Role.MEMBER)) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "내 계정은 끄거나 관리자에서 내릴 수 없어요");
        }
        if (active != null) {
            u.setActive(active);
            if (!active) {
                deviceLogins.removeUserTokens(u.getUsername());  // 기기에 유지된 로그인도 끊는다
            }
        }
        if (role != null) {
            u.setRole(role);
        }
        if (displayName != null && !displayName.isBlank()) {
            u.setDisplayName(displayName);
        }
        if (password != null && !password.isEmpty()) {
            checkPassword(password);
            u.setPasswordHash(encoder.encode(password));
            deviceLogins.removeUserTokens(u.getUsername());  // 비밀번호를 바꾸면 다른 기기는 다시 로그인
        }
        return u;
    }

    private static void checkPassword(String password) {
        if (password == null || password.length() < MIN_PASSWORD) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "비밀번호는 " + MIN_PASSWORD + "자 이상이에요");
        }
    }
}
