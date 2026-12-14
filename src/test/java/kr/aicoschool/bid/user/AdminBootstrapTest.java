package kr.aicoschool.bid.user;

import org.junit.jupiter.api.Test;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AdminBootstrapTest {

    @Test
    void 계정이_없고_환경변수가_있으면_관리자를_만든다() throws Exception {
        AppUserRepository repo = mock(AppUserRepository.class);
        UserService svc = mock(UserService.class);
        when(repo.count()).thenReturn(0L);
        new AdminBootstrap(repo, svc, "boss", "long-password").run(null);
        verify(svc).create("boss", "long-password", "관리자", AppUser.Role.ADMIN);
    }

    @Test
    void 계정이_있으면_아무것도_안_한다() throws Exception {
        AppUserRepository repo = mock(AppUserRepository.class);
        UserService svc = mock(UserService.class);
        when(repo.count()).thenReturn(3L);
        new AdminBootstrap(repo, svc, "boss", "long-password").run(null);
        verify(svc, never()).create(any(), any(), any(), any());
    }

    @Test
    void 환경변수가_없으면_만들지_않는다() throws Exception {
        AppUserRepository repo = mock(AppUserRepository.class);
        UserService svc = mock(UserService.class);
        when(repo.count()).thenReturn(0L);
        new AdminBootstrap(repo, svc, "", "").run(null);
        verify(svc, never()).create(any(), any(), any(), any());
    }
}
