package kr.aicoschool.bid.deal;

import kr.aicoschool.bid.user.UserService;
import kr.aicoschool.bid.web.ApiError;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 제출 준비 체크리스트(딜마다). 회사 기본 서류로 한꺼번에 채울 수 있다. */
@RestController
@RequestMapping("/api")
public class ChecklistController {

    public record Item(long id, String text, boolean done, String doneByName, Instant doneAt) {
    }

    public record Add(List<String> texts) {
    }

    public record Change(Boolean done, String text) {
    }

    static final int MAX_ITEMS = 60;

    private final JdbcTemplate jdbc;
    private final UserService users;
    private final Clock clock;

    public ChecklistController(JdbcTemplate jdbc, UserService users, Clock clock) {
        this.jdbc = jdbc;
        this.users = users;
        this.clock = clock;
    }

    @GetMapping("/deals/{dealId}/checklist")
    public List<Item> list(@PathVariable long dealId) {
        requireDeal(dealId);
        return items(dealId);
    }

    /** 여러 줄을 한 번에 더한다. 이미 있는 줄(같은 글)은 건너뛴다. */
    @PostMapping("/deals/{dealId}/checklist")
    @Transactional
    public List<Item> add(@PathVariable long dealId, @RequestBody Add body) {
        requireDeal(dealId);
        List<Item> now = items(dealId);
        Set<String> have = new HashSet<>();
        now.forEach(i -> have.add(i.text()));
        int sort = now.size();
        for (String raw : body.texts() == null ? List.<String>of() : body.texts()) {
            String t = raw == null ? "" : raw.strip();
            if (t.isEmpty() || !have.add(t)) {
                continue;
            }
            if (t.length() > 200) {
                throw new ApiError(HttpStatus.BAD_REQUEST, "한 줄은 200자 안으로 적어 주세요");
            }
            if (sort >= MAX_ITEMS) {
                throw new ApiError(HttpStatus.BAD_REQUEST, "체크리스트는 " + MAX_ITEMS + "줄까지예요");
            }
            jdbc.update("insert into deal_checklist_item (deal_id, text, sort) values (?, ?, ?)", dealId, t, sort++);
        }
        return items(dealId);
    }

    @PatchMapping("/checklist/{id}")
    public Item change(@PathVariable long id, @RequestBody Change body, Authentication auth) {
        Long dealId = dealOf(id);
        if (body.text() != null) {
            String t = body.text().strip();
            if (t.isEmpty() || t.length() > 200) {
                throw new ApiError(HttpStatus.BAD_REQUEST, "한 줄은 200자 안으로 적어 주세요");
            }
            jdbc.update("update deal_checklist_item set text = ? where id = ?", t, id);
        }
        if (body.done() != null) {
            if (body.done()) {
                jdbc.update("update deal_checklist_item set done = true, done_by = ?, done_at = ? where id = ?",
                        users.current(auth).getId(), Timestamp.from(clock.instant()), id);
            } else {
                jdbc.update("update deal_checklist_item set done = false, done_by = null, done_at = null where id = ?", id);
            }
        }
        return items(dealId).stream().filter(i -> i.id() == id).findFirst().orElseThrow();
    }

    @DeleteMapping("/checklist/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id) {
        if (jdbc.update("delete from deal_checklist_item where id = ?", id) == 0) {
            throw new ApiError(HttpStatus.NOT_FOUND, "이미 지운 줄이에요");
        }
    }

    private List<Item> items(long dealId) {
        return jdbc.query("""
                select c.id, c.text, c.done, u.display_name, c.done_at from deal_checklist_item c
                left join app_user u on u.id = c.done_by where c.deal_id = ? order by c.sort, c.id""",
                (rs, i) -> new Item(rs.getLong(1), rs.getString(2), rs.getBoolean(3), rs.getString(4),
                        rs.getTimestamp(5) == null ? null : rs.getTimestamp(5).toInstant()), dealId);
    }

    private void requireDeal(long dealId) {
        Integer n = jdbc.queryForObject("select count(*) from deal where id = ?", Integer.class, dealId);
        if (n == null || n == 0) {
            throw new ApiError(HttpStatus.NOT_FOUND, "없는 영업 건이에요");
        }
    }

    private Long dealOf(long itemId) {
        List<Long> d = jdbc.queryForList("select deal_id from deal_checklist_item where id = ?", Long.class, itemId);
        if (d.isEmpty()) {
            throw new ApiError(HttpStatus.NOT_FOUND, "없는 줄이에요");
        }
        return d.getFirst();
    }
}
