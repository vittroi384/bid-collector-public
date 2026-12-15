package kr.aicoschool.bid.deal;

import kr.aicoschool.bid.user.UserService;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.sql.Array;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

@RestController
@RequestMapping("/api")
public class DealController {

    public record StatusChange(DealStatus status) {
    }

    public record DealEdit(Long assigneeId, Long bidAmount, LocalDate dueDate) {
    }

    public record NoteBody(String body) {
    }

    public record BoardCard(long dealId, DealStatus status, long noticeId, String title, String organization,
                            Instant deadlineAt, Long assigneeId, String assigneeName, Long bidAmount, LocalDate dueDate,
                            Instant updatedAt, List<String> categories, List<String> tags) {
    }

    public record BoardColumn(DealStatus status, String label, int count, List<BoardCard> cards) {
    }

    private final DealService deals;
    private final UserService users;
    private final NamedParameterJdbcTemplate jdbc;

    public DealController(DealService deals, UserService users, NamedParameterJdbcTemplate jdbc) {
        this.deals = deals;
        this.users = users;
        this.jdbc = jdbc;
    }

    @PostMapping("/notices/{noticeId}/deal")
    public DealService.DealView create(@PathVariable long noticeId, Authentication auth) {
        return deals.createForNotice(noticeId, users.current(auth));
    }

    /** 관심 해제: 아직 "관심" 단계일 때만 딜을 지운다(메모·이력도 같이). 검토 뒤로는 "포기"로 옮긴다. */
    @DeleteMapping("/notices/{noticeId}/deal")
    public void delete(@PathVariable long noticeId) {
        deals.deleteInterest(noticeId);
    }

    @GetMapping("/deals/{id}")
    public DealService.DealView get(@PathVariable long id) {
        return deals.find(id);
    }

    @PostMapping("/deals/{id}/status")
    public DealService.DealView status(@PathVariable long id, @RequestBody StatusChange body, Authentication auth) {
        return deals.changeStatus(id, body.status(), users.current(auth));
    }

    /** 담당·금액·내부 마감을 한꺼번에 바꾼다(비운 값은 비운다). */
    @PutMapping("/deals/{id}")
    public DealService.DealView edit(@PathVariable long id, @RequestBody DealEdit body) {
        return deals.edit(id, body.assigneeId(), body.bidAmount(), body.dueDate());
    }

    @PostMapping("/deals/{id}/notes")
    public DealService.DealView note(@PathVariable long id, @RequestBody NoteBody body, Authentication auth) {
        return deals.addNote(id, body.body(), users.current(auth));
    }

    /** 파이프라인 보드: 단계마다 칸 하나. 끝난 칸(수주·탈락·포기)은 최근 바뀐 50개만. */
    @GetMapping("/board")
    public List<BoardColumn> board(@RequestParam(defaultValue = "false") boolean mine, Authentication auth) {
        var p = new MapSqlParameterSource();
        String where = "";
        if (mine) {
            where = " where d.assignee_id = :me";
            p.addValue("me", users.current(auth).getId());
        }
        List<BoardCard> cards = jdbc.query("""
                select d.id, d.status, n.id as notice_id, n.title, n.organization, n.deadline_at, d.assignee_id,
                       u.display_name, d.bid_amount, d.due_date, d.updated_at, n.categories, n.tags
                from deal d join notice n on n.id = d.notice_id left join app_user u on u.id = d.assignee_id
                """ + where + " order by d.updated_at desc", p, (rs, i) -> new BoardCard(
                rs.getLong("id"), DealStatus.valueOf(rs.getString("status")), rs.getLong("notice_id"),
                rs.getString("title"), rs.getString("organization"), instant(rs.getTimestamp("deadline_at")),
                (Long) rs.getObject("assignee_id"), rs.getString("display_name"), (Long) rs.getObject("bid_amount"),
                rs.getObject("due_date", LocalDate.class), instant(rs.getTimestamp("updated_at")),
                strings(rs.getArray("categories")), strings(rs.getArray("tags"))));
        Map<DealStatus, List<BoardCard>> by = new EnumMap<>(DealStatus.class);
        for (DealStatus s : DealStatus.values()) {
            by.put(s, new ArrayList<>());
        }
        cards.forEach(c -> by.get(c.status()).add(c));
        List<BoardColumn> cols = new ArrayList<>();
        for (DealStatus s : DealStatus.values()) {
            List<BoardCard> list = by.get(s);
            if (!s.isClosed()) {
                // 진행 중인 칸은 마감 가까운 것부터
                list.sort(Comparator.comparing(BoardCard::deadlineAt, Comparator.nullsLast(Comparator.naturalOrder())));
            }
            cols.add(new BoardColumn(s, s.label(), list.size(), s.isClosed() ? list.subList(0, Math.min(50, list.size())) : list));
        }
        return cols;
    }

    static Instant instant(java.sql.Timestamp t) {
        return t == null ? null : t.toInstant();
    }

    static List<String> strings(Array a) throws SQLException {
        return a == null ? List.of() : List.of((String[]) a.getArray());
    }
}
