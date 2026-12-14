package kr.aicoschool.bid.calendar;

import kr.aicoschool.bid.user.UserService;
import kr.aicoschool.bid.web.ApiError;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

@RestController
@RequestMapping("/api/calendar")
public class CalendarController {

    /** 한 번에 볼 수 있는 기간(달력 한 장 + 앞뒤 주) */
    static final long MAX_DAYS = 62;

    private final CalendarService calendar;
    private final UserService users;
    private final Clock clock;

    public CalendarController(CalendarService calendar, UserService users, Clock clock) {
        this.calendar = calendar;
        this.users = users;
        this.clock = clock;
    }

    @GetMapping
    public CalendarService.Month month(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                       @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                       @RequestParam(defaultValue = "false") boolean mine,
                                       @RequestParam(defaultValue = "false") boolean all,
                                       Authentication auth) {
        if (to.isBefore(from) || ChronoUnit.DAYS.between(from, to) > MAX_DAYS) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "기간은 " + MAX_DAYS + "일 안으로 골라 주세요");
        }
        Long me = mine ? users.current(auth).getId() : null;
        return calendar.month(from, to, me, all);
    }

    /** 내가 맡은 영업 일정(지난 7일부터 앞으로 전부)을 달력 앱에 넣을 .ics 파일로. */
    @GetMapping("/my.ics")
    public ResponseEntity<byte[]> ics(Authentication auth) {
        var me = users.current(auth);
        var events = calendar.mine(me.getId(), clock.instant().minus(Duration.ofDays(7)));
        byte[] body = Ics.write(events, clock.instant()).getBytes(StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "calendar", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("내-영업-일정.ics", StandardCharsets.UTF_8).build().toString())
                .body(body);
    }
}
