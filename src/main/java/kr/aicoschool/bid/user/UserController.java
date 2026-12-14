package kr.aicoschool.bid.user;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api")
public class UserController {

    public record UserView(long id, String username, String displayName, AppUser.Role role, boolean active) {
        static UserView of(AppUser u) {
            return new UserView(u.getId(), u.getUsername(), u.getDisplayName(), u.getRole(), u.isActive());
        }
    }

    public record CreateUser(String username, String password, String displayName, AppUser.Role role) {
    }

    public record UpdateUser(Boolean active, AppUser.Role role, String displayName, String password) {
    }

    private final UserService users;

    public UserController(UserService users) {
        this.users = users;
    }

    @GetMapping("/me")
    public UserView me(Authentication auth) {
        return UserView.of(users.current(auth));
    }

    /** 담당자 고르기에 쓰므로 로그인한 누구나 본다. 바꾸기는 관리자만. */
    @GetMapping("/users")
    public List<UserView> list() {
        return users.list().stream().map(UserView::of).toList();
    }

    @PostMapping("/users")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public UserView create(@RequestBody CreateUser body) {
        return UserView.of(users.create(body.username(), body.password(), body.displayName(), body.role()));
    }

    @PatchMapping("/users/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public UserView update(@PathVariable long id, @RequestBody UpdateUser body, Authentication auth) {
        return UserView.of(users.update(id, body.active(), body.role(), body.displayName(), body.password(), users.current(auth)));
    }
}
