package kr.aicoschool.bid.deal;

import kr.aicoschool.bid.notice.NoticeRepository;
import kr.aicoschool.bid.user.AppUser;
import kr.aicoschool.bid.user.AppUserRepository;
import kr.aicoschool.bid.web.ApiError;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 딜 만들기·단계 옮기기·담당·메모. 단계를 옮길 때마다 기록(deal_status_history)을 한 줄 남긴다. */
@Service
public class DealService {

    public static final int MAX_NOTE = 4000;

    public record Person(long id, String name) {
    }

    public record NoteView(long id, Person author, String body, Instant createdAt) {
    }

    public record HistoryView(DealStatus from, DealStatus to, Person by, Instant at) {
    }

    public record DealView(long id, long noticeId, DealStatus status, String statusLabel, Person assignee,
                           Long bidAmount, LocalDate dueDate, Instant createdAt, Instant updatedAt,
                           List<NoteView> notes, List<HistoryView> history) {
    }

    private final DealRepository deals;
    private final DealNoteRepository notes;
    private final DealStatusHistoryRepository history;
    private final NoticeRepository noticeRepo;
    private final AppUserRepository users;
    private final Clock clock;

    public DealService(DealRepository deals, DealNoteRepository notes, DealStatusHistoryRepository history,
                       NoticeRepository noticeRepo, AppUserRepository users, Clock clock) {
        this.deals = deals;
        this.notes = notes;
        this.history = history;
        this.noticeRepo = noticeRepo;
        this.users = users;
        this.clock = clock;
    }

    /** 공고에 "관심" 표시. 이미 딜이 있으면 그대로 돌려준다(두 번 눌러도 하나). 담당은 누른 사람. */
    @Transactional
    public DealView createForNotice(long noticeId, AppUser actor) {
        var existing = deals.findByNoticeId(noticeId);
        if (existing.isPresent()) {
            return view(existing.get());
        }
        if (!noticeRepo.existsById(noticeId)) {
            throw new ApiError(HttpStatus.NOT_FOUND, "없는 공고예요");
        }
        Instant now = clock.instant();
        Deal d = deals.save(new Deal(noticeId, actor.getId(), actor.getId(), now));
        history.save(new DealStatusHistory(d.getId(), null, DealStatus.INTEREST, actor.getId(), now));
        return view(d);
    }

    @Transactional
    public void deleteInterest(long noticeId) {
        Deal d = deals.findByNoticeId(noticeId).orElseThrow(() -> new ApiError(HttpStatus.NOT_FOUND, "관심 등록된 공고가 아니에요"));
        if (d.getStatus() != DealStatus.INTEREST) {
            throw new ApiError(HttpStatus.CONFLICT, "검토를 시작한 공고는 해제 대신 '포기'로 옮겨 주세요");
        }
        deals.delete(d);
    }

    @Transactional
    public DealView changeStatus(long dealId, DealStatus to, AppUser actor) {
        if (to == null) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "옮길 단계를 골라 주세요");
        }
        Deal d = get(dealId);
        String why = DealStatus.whyNot(d.getStatus(), to);
        if (why != null) {
            throw new ApiError(HttpStatus.CONFLICT, why);
        }
        Instant now = clock.instant();
        history.save(new DealStatusHistory(d.getId(), d.getStatus(), to, actor.getId(), now));
        d.moveTo(to, now);
        return view(d);
    }

    @Transactional
    public DealView edit(long dealId, Long assigneeId, Long bidAmount, LocalDate dueDate) {
        Deal d = get(dealId);
        if (assigneeId != null && users.findById(assigneeId).filter(AppUser::isActive).isEmpty()) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "담당자를 다시 골라 주세요");
        }
        if (bidAmount != null && bidAmount < 0) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "금액은 0원 이상이에요");
        }
        d.edit(assigneeId, bidAmount, dueDate, clock.instant());
        return view(d);
    }

    @Transactional
    public DealView addNote(long dealId, String body, AppUser actor) {
        if (body == null || body.isBlank()) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "메모 내용을 적어 주세요");
        }
        if (body.length() > MAX_NOTE) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "메모는 " + MAX_NOTE + "자까지 적을 수 있어요");
        }
        Deal d = get(dealId);
        Instant now = clock.instant();
        notes.save(new DealNote(d.getId(), actor.getId(), body, now));
        d.touch(now);
        return view(d);
    }

    @Transactional(readOnly = true)
    public DealView find(long dealId) {
        return view(get(dealId));
    }

    @Transactional(readOnly = true)
    public DealView findByNotice(long noticeId) {
        return deals.findByNoticeId(noticeId).map(this::view).orElse(null);
    }

    private Deal get(long id) {
        return deals.findById(id).orElseThrow(() -> new ApiError(HttpStatus.NOT_FOUND, "없는 딜이에요"));
    }

    private DealView view(Deal d) {
        Map<Long, AppUser> people = users.findAll().stream().collect(Collectors.toMap(AppUser::getId, Function.identity()));
        Function<Long, Person> person = id -> {
            if (id == null) {
                return null;
            }
            AppUser u = people.get(id);
            return new Person(id, u == null ? "알 수 없음" : u.getDisplayName());
        };
        List<NoteView> ns = notes.findByDealIdOrderByCreatedAtAscIdAsc(d.getId()).stream()
                .map(n -> new NoteView(n.getId(), person.apply(n.getAuthorId()), n.getBody(), n.getCreatedAt()))
                .toList();
        List<HistoryView> hs = history.findByDealIdOrderByChangedAtAscIdAsc(d.getId()).stream()
                .map(h -> new HistoryView(h.getFromStatus(), h.getToStatus(), person.apply(h.getChangedBy()), h.getChangedAt()))
                .toList();
        return new DealView(d.getId(), d.getNoticeId(), d.getStatus(), d.getStatus().label(), person.apply(d.getAssigneeId()),
                d.getBidAmount(), d.getDueDate(), d.getCreatedAt(), d.getUpdatedAt(), ns, hs);
    }
}
