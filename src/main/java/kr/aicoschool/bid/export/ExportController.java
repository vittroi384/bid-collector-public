package kr.aicoschool.bid.export;

import kr.aicoschool.bid.audit.AuditAction;
import kr.aicoschool.bid.audit.AuditService;
import kr.aicoschool.bid.config.BidProperties;
import kr.aicoschool.bid.deal.DealStatus;
import kr.aicoschool.bid.saved.ListFilter;
import kr.aicoschool.bid.user.AppUser;
import kr.aicoschool.bid.user.UserService;
import kr.aicoschool.bid.web.NoticeQuery;
import org.dhatim.fastexcel.Workbook;
import org.dhatim.fastexcel.Worksheet;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 엑셀(.xlsx) 내보내기: 공고 목록(화면의 지금 조건 그대로)과 파이프라인.
 * 머리는 한국어, 금액은 숫자(#,##0 원), 날짜는 엑셀 날짜(한국 시각)라 엑셀에서 바로 정렬·합계가 된다.
 * 한 번에 MAX_ROWS 건까지만 담고, 몇 건 중 몇 건인지 "안내" 시트와 응답 헤더(X-Total-Count·X-Exported-Count)에 적는다.
 */
@RestController
@RequestMapping("/api/export")
public class ExportController {

    public static final int MAX_ROWS = 5_000;
    private static final MediaType XLSX = MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    private static final String MONEY = "#,##0";
    private static final String DATETIME = "yyyy-mm-dd hh:mm";
    private static final String DATE = "yyyy-mm-dd";

    private final NoticeQuery query;
    private final NamedParameterJdbcTemplate jdbc;
    private final UserService users;
    private final AuditService audit;
    private final Clock clock;
    private final ZoneId zone;

    public ExportController(NoticeQuery query, NamedParameterJdbcTemplate jdbc, UserService users, AuditService audit,
                            Clock clock, BidProperties props) {
        this.query = query;
        this.jdbc = jdbc;
        this.users = users;
        this.audit = audit;
        this.clock = clock;
        this.zone = props.zone();
    }

    @GetMapping("/notices.xlsx")
    public ResponseEntity<byte[]> notices(@ModelAttribute ListFilter filter, Authentication auth) {
        AppUser me = users.current(auth);
        ListFilter f = filter.normalized();
        LocalDate today = LocalDate.ofInstant(clock.instant(), zone);
        NoticeQuery.Page page = query.search(f.toQuery(today, 0, MAX_ROWS), f.isMine() ? me.getId() : null);

        String[] head = {"마감", "공고명", "기관", "금액(원)", "분야", "표시", "출처", "공고일", "영업 단계", "담당", "원문 주소"};
        byte[] file = workbook("공고", head, (ws, r, it) -> {
            NoticeQuery.Item n = (NoticeQuery.Item) it;
            dateTime(ws, r, 0, n.deadlineAt());
            ws.value(r, 1, n.title());
            ws.value(r, 2, n.organization());
            if (n.amount() != null) {
                ws.value(r, 3, n.amount());
            }
            ws.value(r, 4, String.join(", ", n.categories()));
            ws.value(r, 5, String.join(", ", n.tags()));
            ws.value(r, 6, n.sourceLabel());
            dateTime(ws, r, 7, n.postedAt());
            if (n.deal() != null) {
                ws.value(r, 8, n.deal().statusLabel());
                ws.value(r, 9, n.deal().assigneeName());
            }
            ws.value(r, 10, n.detailUrl());
        }, new int[]{17, 60, 28, 16, 18, 22, 14, 17, 10, 12, 40}, new int[]{3}, new int[]{0, 7},
                List.copyOf(page.items()), page.total(), "공고 목록");
        audit.record(me, AuditAction.EXPORT, "공고 목록", page.items().size() + "건 / 조건에 맞는 " + page.total() + "건");
        return xlsx(file, "공고목록", page.total(), page.items().size());
    }

    private record DealRow(String status, String title, String organization, Instant deadlineAt, LocalDate dueDate,
                           String assignee, Long bidAmount, Long amount, Instant updatedAt, int notes, String url) {
    }

    @GetMapping("/pipeline.xlsx")
    public ResponseEntity<byte[]> pipeline(@RequestParam(defaultValue = "false") boolean mine, Authentication auth) {
        AppUser me = users.current(auth);
        var p = new MapSqlParameterSource("limit", MAX_ROWS);
        String where = "";
        if (mine) {
            where = " where d.assignee_id = :me";
            p.addValue("me", me.getId());
        }
        long total = jdbc.queryForObject("select count(*) from deal d" + where, p, Long.class);
        // 진행 중 단계 먼저(관심 → 제출), 그 안에서 마감 가까운 순. 끝난 것은 최근 바뀐 순
        List<DealRow> rows = jdbc.query("""
                select d.status, n.title, n.organization, n.deadline_at, d.due_date, u.display_name, d.bid_amount, n.amount,
                       d.updated_at, n.detail_url, (select count(*) from deal_note x where x.deal_id = d.id) as notes
                from deal d join notice n on n.id = d.notice_id left join app_user u on u.id = d.assignee_id
                """ + where + " " + """
                 order by case d.status when 'INTEREST' then 0 when 'REVIEW' then 1 when 'SUBMITTED' then 2
                                        when 'WON' then 3 when 'LOST' then 4 else 5 end,
                          case when d.status in ('INTEREST', 'REVIEW', 'SUBMITTED') then n.deadline_at end asc nulls last,
                          d.updated_at desc, d.id
                 limit :limit""", p, (rs, i) -> new DealRow(DealStatus.valueOf(rs.getString("status")).label(),
                rs.getString("title"), rs.getString("organization"), ts(rs.getTimestamp("deadline_at")),
                rs.getObject("due_date", LocalDate.class), rs.getString("display_name"), (Long) rs.getObject("bid_amount"),
                (Long) rs.getObject("amount"), ts(rs.getTimestamp("updated_at")), rs.getInt("notes"), rs.getString("detail_url")));

        String[] head = {"단계", "공고명", "기관", "공고 마감", "우리 마감", "담당", "써 낸 금액(원)", "공고 금액(원)", "최근 변경", "메모 수", "원문 주소"};
        byte[] file = workbook("파이프라인", head, (ws, r, it) -> {
            DealRow d = (DealRow) it;
            ws.value(r, 0, d.status());
            ws.value(r, 1, d.title());
            ws.value(r, 2, d.organization());
            dateTime(ws, r, 3, d.deadlineAt());
            if (d.dueDate() != null) {
                ws.value(r, 4, d.dueDate());
            }
            ws.value(r, 5, d.assignee());
            if (d.bidAmount() != null) {
                ws.value(r, 6, d.bidAmount());
            }
            if (d.amount() != null) {
                ws.value(r, 7, d.amount());
            }
            dateTime(ws, r, 8, d.updatedAt());
            ws.value(r, 9, d.notes());
            ws.value(r, 10, d.url());
        }, new int[]{8, 60, 28, 17, 12, 12, 16, 16, 17, 8, 40}, new int[]{6, 7}, new int[]{3, 8},
                List.copyOf(rows), total, "파이프라인");
        audit.record(me, AuditAction.EXPORT, "파이프라인", rows.size() + "건" + (mine ? " (내 담당)" : ""));
        return xlsx(file, "파이프라인", total, rows.size());
    }

    @FunctionalInterface
    private interface RowWriter {
        void write(Worksheet ws, int row, Object item);
    }

    private byte[] workbook(String sheet, String[] head, RowWriter writer, int[] widths, int[] moneyCols, int[] dateTimeCols,
                            List<?> items, long total, String what) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            Workbook wb = new Workbook(out, "bid-collector", "1.0");
            Worksheet ws = wb.newWorksheet(sheet);
            for (int c = 0; c < head.length; c++) {
                ws.value(0, c, head[c]);
                ws.width(c, widths[c]);
            }
            ws.range(0, 0, 0, head.length - 1).style().bold().fillColor("F2F4F6").set();
            ws.freezePane(0, 1);
            for (int i = 0; i < items.size(); i++) {
                writer.write(ws, i + 1, items.get(i));
            }
            int last = Math.max(1, items.size());
            for (int c : moneyCols) {
                ws.range(1, c, last, c).style().format(MONEY).set();
            }
            for (int c : dateTimeCols) {
                ws.range(1, c, last, c).style().format(DATETIME).set();
            }
            // 우리 마감(날짜만) 같은 LocalDate 칸은 날짜 형식
            for (int c = 0; c < head.length; c++) {
                if (head[c].equals("우리 마감")) {
                    ws.range(1, c, last, c).style().format(DATE).set();
                }
            }
            if (!items.isEmpty()) {
                ws.setAutoFilter(0, 0, head.length - 1);
            }

            Worksheet info = wb.newWorksheet("안내");
            info.width(0, 16);
            info.width(1, 60);
            info.value(0, 0, "내용");
            info.value(0, 1, what);
            info.value(1, 0, "내려받은 때");
            info.value(1, 1, LocalDateTime.ofInstant(clock.instant(), zone).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")) + " (한국 시각)");
            info.value(2, 0, "담은 건수");
            info.value(2, 1, items.size() + "건" + (total > items.size()
                    ? " (조건에 맞는 " + total + "건 중 앞의 " + MAX_ROWS + "건까지만 담았어요. 조건을 좁혀 다시 받아 주세요)" : ""));
            info.value(3, 0, "금액·날짜");
            info.value(3, 1, "금액은 원 단위 숫자, 날짜는 한국 시각이에요");
            info.range(0, 0, 3, 0).style().bold().set();
            wb.finish();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }

    private void dateTime(Worksheet ws, int r, int c, Instant at) {
        if (at != null) {
            ws.value(r, c, LocalDateTime.ofInstant(at, zone));
        }
    }

    private ResponseEntity<byte[]> xlsx(byte[] file, String base, long total, int exported) {
        String name = base + "-" + LocalDate.ofInstant(clock.instant(), zone).format(DateTimeFormatter.BASIC_ISO_DATE) + ".xlsx";
        return ResponseEntity.ok()
                .contentType(XLSX)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(name, StandardCharsets.UTF_8).build().toString())
                .header("X-Total-Count", String.valueOf(total))
                .header("X-Exported-Count", String.valueOf(exported))
                .body(file);
    }

    private static Instant ts(Timestamp t) {
        return t == null ? null : t.toInstant();
    }
}
