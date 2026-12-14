package kr.aicoschool.bid.user;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * 계정이 하나도 없을 때만 첫 관리자를 만든다(환경 변수 BID_ADMIN_USERNAME / BID_ADMIN_PASSWORD).
 * 이미 계정이 있으면 아무것도 안 한다 → 환경 변수를 남겨 둬도 비밀번호가 다시 덮이지 않는다.
 */
@Component
@Order(0)
public class AdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

    private final AppUserRepository users;
    private final UserService userService;
    private final String username;
    private final String password;

    public AdminBootstrap(AppUserRepository users, UserService userService,
                          @Value("${BID_ADMIN_USERNAME:}") String username,
                          @Value("${BID_ADMIN_PASSWORD:}") String password) {
        this.users = users;
        this.userService = userService;
        this.username = username;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (users.count() > 0) {
            return;
        }
        if (username.isBlank() || password.isBlank()) {
            log.warn("계정이 없어요. BID_ADMIN_USERNAME / BID_ADMIN_PASSWORD 를 넣고 다시 켜면 첫 관리자가 만들어져요");
            return;
        }
        userService.create(username, password, "관리자", AppUser.Role.ADMIN);
        log.info("첫 관리자 계정을 만들었어요: {}", username);
    }
}
