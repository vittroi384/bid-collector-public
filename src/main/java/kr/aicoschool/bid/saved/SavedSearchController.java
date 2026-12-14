package kr.aicoschool.bid.saved;

import kr.aicoschool.bid.config.BidProperties;
import kr.aicoschool.bid.user.UserService;
import kr.aicoschool.bid.web.ApiError;
import kr.aicoschool.bid.web.NoticeQuery;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.ObjectMapper;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

/**
 * 저장 검색(사람마다). 목록 조건에 이름을 붙여 두고, 칩을 누르면 그 조건으로 목록을 연다.
 * "새 공고 N" = 마지막으로 연 뒤(안 열었으면 저장한 뒤) 처음 모은 공고 중 조건에 맞는 수.
 */
@RestController
@RequestMapping("/api/saved-searches")
public class SavedSearchController {

    public static final int MAX_PER_USER = 20;
    public static final int MAX_NAME = 30;

    public record NewSearch(String name, ListFilter filters) {
    }

    public record View(long id, String name, ListFilter filters, long newCount, Instant lastOpenedAt, Instant createdAt) {
    }

    private record Row(long id, String name, String filters, Instant lastOpenedAt, Instant createdAt) {
    }

    private final JdbcTemplate jdbc;
    private final NoticeQuery query;
    private final UserService users;
    private final ObjectMapper json;
    private final Clock clock;
    private final ZoneId zone;

    public SavedSearchController(JdbcTemplate jdbc, NoticeQuery query, UserService users, ObjectMapper json,
                                 Clock clock, BidProperties props) {
        this.jdbc = jdbc;
        this.query = query;
        this.users = users;
        this.json = json;
        this.clock = clock;
        this.zone = props.zone();
    }

    @GetMapping
    public List<View> list(Authentication auth) {
        long me = users.current(auth).getId();
        return rows(me, null).stream().map(r -> view(r, me)).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public View create(@RequestBody NewSearch body, Authentication auth) {
        long me = users.current(auth).getId();
        String name = body.name() == null ? "" : body.name().strip();
        if (name.isEmpty() || name.length() > MAX_NAME) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "이름을 " + MAX_NAME + "자 안으로 적어 주세요");
        }
        Integer count = jdbc.queryForObject("select count(*) from saved_search where user_id = ?", Integer.class, me);
        if (count != null && count >= MAX_PER_USER) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "저장 검색은 " + MAX_PER_USER + "개까지예요. 안 쓰는 것을 지워 주세요");
        }
        ListFilter filters = (body.filters() == null ? ListFilter.empty() : body.filters()).normalized();
        Instant now = clock.instant();
        Long id;
        try {
            // 막 저장한 검색은 "새 공고 0" 에서 시작
            id = jdbc.queryForObject("insert into saved_search (user_id, name, filters, last_opened_at, created_at) values (?, ?, ?, ?, ?) returning id",
                    Long.class, me, name, json.writeValueAsString(filters), Timestamp.from(now), Timestamp.from(now));
        } catch (DuplicateKeyException e) {
            throw new ApiError(HttpStatus.CONFLICT, "같은 이름의 저장 검색이 있어요");
        }
        return view(rows(me, id).getFirst(), me);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id, Authentication auth) {
        long me = users.current(auth).getId();
        if (jdbc.update("delete from saved_search where id = ? and user_id = ?", id, me) == 0) {
            throw new ApiError(HttpStatus.NOT_FOUND, "이미 지워진 저장 검색이에요");
        }
    }

    /** 칩을 눌러 열었음: 새 공고 수를 0 으로. */
    @PostMapping("/{id}/open")
    public View open(@PathVariable long id, Authentication auth) {
        long me = users.current(auth).getId();
        if (jdbc.update("update saved_search set last_opened_at = ? where id = ? and user_id = ?", Timestamp.from(clock.instant()), id, me) == 0) {
            throw new ApiError(HttpStatus.NOT_FOUND, "없는 저장 검색이에요");
        }
        return view(rows(me, id).getFirst(), me);
    }

    private List<Row> rows(long me, Long id) {
        String sql = "select id, name, filters, last_opened_at, created_at from saved_search where user_id = ? and (cast(? as bigint) is null or id = ?)"
                + " order by created_at, id";
        return jdbc.query(sql, (rs, i) -> new Row(rs.getLong(1), rs.getString(2), rs.getString(3),
                ts(rs.getTimestamp(4)), ts(rs.getTimestamp(5))), me, id, id);
    }

    private View view(Row r, long me) {
        ListFilter f;
        try {
            f = json.readValue(r.filters(), ListFilter.class);
        } catch (RuntimeException e) {
            // 저장 모양이 바뀌어 못 읽으면 기본 조건으로 보여 준다(칩은 남겨 지울 수 있게)
            f = ListFilter.empty();
        }
        LocalDate today = LocalDate.ofInstant(clock.instant(), zone);
        Instant since = r.lastOpenedAt() != null ? r.lastOpenedAt() : r.createdAt();
        long n = query.countSeenAfter(f.toQuery(today, 0, 1), f.isMine() ? me : null, since);
        return new View(r.id(), r.name(), f, n, r.lastOpenedAt(), r.createdAt());
    }

    private static Instant ts(Timestamp t) {
        return t == null ? null : t.toInstant();
    }
}
