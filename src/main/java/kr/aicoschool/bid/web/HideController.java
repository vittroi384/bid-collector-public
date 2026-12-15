package kr.aicoschool.bid.web;

import kr.aicoschool.bid.collect.IngestService;
import kr.aicoschool.bid.notice.Notice;
import kr.aicoschool.bid.notice.NoticeRepository;
import kr.aicoschool.bid.rule.Classifier;
import kr.aicoschool.bid.user.UserService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.Clock;

/**
 * 공고 한 건만 "관련 없음"으로 숨기기(12-15). 제외 키워드를 만들면 다른 공고까지 빠질 때 쓴다.
 * 숨긴 공고는 제외 표시("숨김")로 목록·보고·통계에서 빠지고, 키워드 다시 적용·다시 수집에도 그대로다.
 */
@RestController
@RequestMapping("/api/notices/{id}/hide")
public class HideController {

    private final NoticeRepository notices;
    private final IngestService ingest;
    private final UserService users;
    private final Clock clock;

    public HideController(NoticeRepository notices, IngestService ingest, UserService users, Clock clock) {
        this.notices = notices;
        this.ingest = ingest;
        this.users = users;
        this.clock = clock;
    }

    @PostMapping
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void hide(@PathVariable long id, Authentication auth) {
        Notice n = find(id);
        if (n.getHiddenAt() == null) {
            n.hide(users.current(auth).getId(), clock.instant());
        }
    }

    @DeleteMapping
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unhide(@PathVariable long id) {
        Notice n = find(id);
        if (n.getHiddenAt() != null) {
            Classifier.Result r = ingest.classifyNow(n.getTitle());
            n.unhide(r.categories(), r.excludedBy());
        }
    }

    private Notice find(long id) {
        return notices.findById(id).orElseThrow(() -> new ApiError(HttpStatus.NOT_FOUND, "없는 공고예요"));
    }
}
