package kr.aicoschool.bid.ai;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;

import jakarta.annotation.PreDestroy;
import kr.aicoschool.bid.link.Attachments.Attachment;
import kr.aicoschool.bid.notice.Notice;
import kr.aicoschool.bid.notice.NoticeRepository;

/**
 * 서식 초안. 공고 화면 버튼 → ai_draft 에 줄을 만들고 뒤에서(한 번에 하나씩) 만든다 → 다 되면 zip 내려받기.
 * - 첨부 한글 문서(서식·제안요청서, 5개까지)를 읽어 빈 칸이 있는 표를 AI 에게 보여 주고, 넣을 값과 제안서 초안을 받는다.
 * - 칸 채우기는 원본 그대로 두고 값만(python-hwpx patch). 결과는 늘 .hwpx(한글에서 열어 .hwp 로 저장 가능).
 * - zip: 채운 서식들 + 제안서_초안.hwpx + 확인할_것.txt(AI 가 [확인 필요]로 둔 것, 못 채운 칸).
 */
@Service
public class AiDraftService {

    private static final Logger log = LoggerFactory.getLogger(AiDraftService.class);
    static final int RFP_CHARS = 80_000;
    static final int FORM_CHARS = 40_000;

    public record FillItem(@JsonPropertyDescription("서식 문서 번호(f 뒤 숫자)") int file,
                           @JsonPropertyDescription("표 번호(t 뒤 숫자)") int table,
                           @JsonPropertyDescription("행 번호") int row,
                           @JsonPropertyDescription("열 번호") int col,
                           @JsonPropertyDescription("넣을 값. 모르면 [확인 필요]") String value) {
    }

    public record SectionItem(@JsonPropertyDescription("절 제목") String heading,
                              @JsonPropertyDescription("문단들") List<String> paragraphs) {
    }

    public record DraftAnswer(@JsonPropertyDescription("서식 빈 칸에 넣을 값") List<FillItem> fills,
                              @JsonPropertyDescription("제안서 초안 제목") String title,
                              @JsonPropertyDescription("제안서 초안 절") List<SectionItem> sections,
                              @JsonPropertyDescription("사람이 직접 확인·채워야 할 것(짧게)") List<String> checks) {
    }

    /** 화면용. */
    public record View(long id, String status, String message, String fileName, Instant requestedAt, Instant finishedAt,
                       String requestedByName) {
    }

    private record Form(Attachment att, String ext, byte[] body, HwpTool.Doc doc) {
    }

    private final AiService ai;
    private final AiContext context;
    private final DocReader docs;
    private final NoticeRepository notices;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "ai-draft");
        t.setDaemon(true);
        return t;
    });

    public AiDraftService(AiService ai, AiContext context, DocReader docs, NoticeRepository notices, JdbcTemplate jdbc,
                          Clock clock) {
        this.ai = ai;
        this.context = context;
        this.docs = docs;
        this.notices = notices;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** 서버가 다시 켜지면 끝나지 못한 작업은 실패로 둔다(다시 누르면 됨). */
    @EventListener(ApplicationReadyEvent.class)
    void failStale() {
        jdbc.update("update ai_draft set status = 'FAILED', finished_at = ?, message = '서버가 다시 시작돼 멈췄어요. 다시 만들어 주세요' "
                + "where status in ('QUEUED', 'RUNNING')", Timestamp.from(clock.instant()));
    }

    @PreDestroy
    void stop() {
        worker.shutdownNow();
    }

    /** 만들기 요청. 이미 만드는 중이면 그 작업 번호. */
    public long request(long noticeId, long userId) {
        if (!ai.enabled()) {
            throw new AiException("AI 키가 아직 없어요. 관리자가 서버 설정(BID_ANTHROPIC_API_KEY)에 넣어야 해요");
        }
        if (!docs.hwp().available()) {
            throw new AiException("서버에 한글 문서 도구(python-hwpx)가 없어 서식 초안을 만들 수 없어요");
        }
        notices.findById(noticeId).orElseThrow(() -> new AiException("없는 공고예요"));
        List<Long> running = jdbc.queryForList("select id from ai_draft where notice_id = ? and status in ('QUEUED', 'RUNNING')",
                Long.class, noticeId);
        if (!running.isEmpty()) {
            return running.getFirst();
        }
        Long id = jdbc.queryForObject("""
                insert into ai_draft (notice_id, requested_by, requested_at, status) values (?, ?, ?, 'QUEUED') returning id""",
                Long.class, noticeId, userId, Timestamp.from(clock.instant()));
        worker.submit(() -> run(id, noticeId));
        return id;
    }

    public View latest(long noticeId) {
        return jdbc.query("""
                select d.id, d.status, d.message, d.file_name, d.requested_at, d.finished_at, u.display_name
                from ai_draft d left join app_user u on u.id = d.requested_by
                where d.notice_id = ? order by d.requested_at desc, d.id desc limit 1""",
                (rs, i) -> new View(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getTimestamp(5).toInstant(), rs.getTimestamp(6) == null ? null : rs.getTimestamp(6).toInstant(),
                        rs.getString(7)), noticeId).stream().findFirst().orElse(null);
    }

    /** 다 된 작업의 zip. 없으면 null. [0]=파일 이름, [1]=바이트 */
    public Object[] file(long draftId) {
        return jdbc.query("select file_name, result from ai_draft where id = ? and status = 'DONE'",
                (rs, i) -> new Object[]{rs.getString(1), rs.getBytes(2)}, draftId).stream().findFirst().orElse(null);
    }

    void run(long draftId, long noticeId) {
        jdbc.update("update ai_draft set status = 'RUNNING' where id = ?", draftId);
        try {
            Result r = make(noticeId);
            jdbc.update("update ai_draft set status = 'DONE', finished_at = ?, message = ?, file_name = ?, result = ? where id = ?",
                    Timestamp.from(clock.instant()), r.message(), r.fileName(), r.zip(), draftId);
        } catch (AiException e) {
            finishFailed(draftId, e.getMessage());
        } catch (RuntimeException | IOException e) {
            log.warn("서식 초안 실패(공고 {}): {}", noticeId, e.toString());
            finishFailed(draftId, "초안을 만들다 문제가 생겼어요. 다시 만들어 주세요");
        }
    }

    private void finishFailed(long draftId, String message) {
        jdbc.update("update ai_draft set status = 'FAILED', finished_at = ?, message = ? where id = ?",
                Timestamp.from(clock.instant()), message, draftId);
    }

    record Result(String fileName, byte[] zip, String message) {
    }

    Result make(long noticeId) throws IOException {
        Notice n = notices.findById(noticeId).orElseThrow(() -> new AiException("없는 공고예요"));
        String raw = jdbc.queryForObject("select raw from notice where id = ?", String.class, noticeId);
        List<Attachment> all = DocReader.attachments(n.getSource(), raw);
        DocReader.Read rfp = docs.firstNoticeText(all, RFP_CHARS);

        List<Form> forms = new ArrayList<>();
        for (Attachment a : DocReader.formDocs(all)) {
            byte[] body = docs.download(a);
            HwpTool.Doc d = body == null ? null : docs.hwp().read(body, DocReader.ext(a));
            if (d != null && d.tables().stream().anyMatch(AiDraftService::fillable)) {
                forms.add(new Form(a, DocReader.ext(a), body, d));
            }
        }
        if (rfp == null && forms.isEmpty()) {
            throw new AiException("읽을 수 있는 공고문·서식(hwp·hwpx·PDF) 첨부가 없어요. 원문에서 직접 확인해 주세요");
        }

        StringBuilder sb = new StringBuilder();
        sb.append("공고 제목: ").append(n.getTitle()).append("\n기관: ").append(n.getOrganization() == null ? "-" : n.getOrganization());
        if (rfp != null) {
            sb.append("\n\n<공고문 이름=\"").append(rfp.name()).append("\"").append(rfp.truncated() ? " 앞부분만" : "")
                    .append(">\n").append(rfp.text()).append("\n</공고문>");
        }
        if (forms.isEmpty()) {
            sb.append("\n\n(채울 서식 표가 없어. fills 는 빈 배열로 두고 제안서 초안만 써.)");
        } else {
            sb.append("\n\n아래는 첨부 서식의 표야. 칸은 r행,c열 '글' 모양이고 '' 는 빈 칸이야. 빈 칸에 넣을 값을 fills 로 줘.\n");
            int budget = FORM_CHARS;
            for (int f = 0; f < forms.size() && budget > 0; f++) {
                Form form = forms.get(f);
                sb.append("\n<서식 f").append(f).append(" 이름=\"").append(form.att().name()).append("\">");
                for (HwpTool.Table t : form.doc().tables()) {
                    if (!fillable(t)) {
                        continue;
                    }
                    String block = render(t);
                    if (block.length() > budget) {
                        break;
                    }
                    budget -= block.length();
                    sb.append("\n[t").append(t.index()).append("] ").append(t.title()).append("\n").append(block);
                }
                sb.append("\n</서식>");
            }
        }
        DraftAnswer a = ai.ask(AiService.DRAFT, ai.props().deepModel(), context.draftSystem(), sb.toString(), noticeId, 20000,
                DraftAnswer.class);

        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        int filledForms = 0;
        int filledCells = 0;
        Set<String> checks = new LinkedHashSet<>(a.checks() == null ? List.of() : a.checks());
        try (ZipOutputStream zip = new ZipOutputStream(bos, StandardCharsets.UTF_8)) {
            Set<String> names = new LinkedHashSet<>();
            for (int f = 0; f < forms.size(); f++) {
                final int fi = f;
                List<HwpTool.Fill> values = (a.fills() == null ? List.<FillItem>of() : a.fills()).stream()
                        .filter(x -> x.file() == fi && x.value() != null && !x.value().isBlank())
                        .map(x -> new HwpTool.Fill(x.table(), x.row(), x.col(), x.value().strip())).toList();
                if (values.isEmpty()) {
                    continue;
                }
                Form form = forms.get(f);
                HwpTool.FillResult[] rep = new HwpTool.FillResult[1];
                byte[] out = docs.hwp().fill(form.body(), form.ext(), values, rep);
                if (out == null) {
                    checks.add("서식 '" + form.att().name() + "' 은 채우지 못했어요. 원본에 직접 적어 주세요");
                    continue;
                }
                filledForms++;
                filledCells += rep[0] == null ? values.size() : rep[0].filled();
                if (rep[0] != null && !rep[0].skipped().isEmpty()) {
                    checks.add("서식 '" + form.att().name() + "' 에서 " + rep[0].skipped().size() + "칸은 자리를 못 찾아 비워 뒀어요");
                }
                put(zip, names, "서식_" + base(form.att().name()) + ".hwpx", out);
                for (HwpTool.Fill v : values) {
                    if (v.value().contains("[확인 필요]")) {
                        checks.add("서식 '" + form.att().name() + "' 표" + v.table() + " " + v.row() + "행 " + v.col() + "열: 확인 필요");
                    }
                }
            }
            HwpTool.Draft draft = new HwpTool.Draft(a.title() == null || a.title().isBlank() ? n.getTitle() + " 제안서 초안" : a.title(),
                    (a.sections() == null ? List.<SectionItem>of() : a.sections()).stream()
                            .map(s -> new HwpTool.Section(s.heading(), s.paragraphs() == null ? List.of() : s.paragraphs())).toList());
            byte[] proposal = docs.hwp().create(draft);
            if (proposal != null) {
                put(zip, names, "제안서_초안.hwpx", proposal);
            } else {
                checks.add("제안서 초안 한글 파일을 만들지 못했어요");
            }
            StringBuilder txt = new StringBuilder("AI 초안입니다. 제출 전에 반드시 사람이 검토해 주세요.\n공고: ")
                    .append(n.getTitle()).append("\n\n확인할 것:\n");
            for (String c : checks) {
                txt.append("- ").append(c).append("\n");
            }
            if (checks.isEmpty()) {
                txt.append("- (AI 가 따로 남긴 것 없음. 그래도 전체를 검토해 주세요)\n");
            }
            put(zip, names, "확인할_것.txt", txt.toString().getBytes(StandardCharsets.UTF_8));
        }
        String msg = "서식 " + filledForms + "개(칸 " + filledCells + "개) 채움, 제안서 초안"
                + (checks.isEmpty() ? "" : ", 확인할 것 " + checks.size() + "개");
        return new Result("AI초안_" + base(n.getTitle()) + ".zip", bos.toByteArray(), msg);
    }

    /** 빈 칸이 있고 글 있는 칸(이름표)도 있는 표. */
    static boolean fillable(HwpTool.Table t) {
        boolean empty = false;
        boolean label = false;
        for (HwpTool.Cell c : t.cells()) {
            if (c.text() == null || c.text().isBlank()) {
                empty = true;
            } else {
                label = true;
            }
        }
        return empty && label;
    }

    /** 표 → "r2: c1 '상호' | c2 ''" 줄들. */
    static String render(HwpTool.Table t) {
        StringBuilder sb = new StringBuilder();
        int row = -1;
        for (HwpTool.Cell c : t.cells()) {
            if (c.row() != row) {
                if (row >= 0) {
                    sb.append("\n");
                }
                row = c.row();
                sb.append("r").append(row).append(":");
            } else {
                sb.append(" |");
            }
            String text = c.text() == null ? "" : c.text().replace("\n", " ");
            sb.append(" c").append(c.col()).append(" '").append(text.length() > 40 ? text.substring(0, 40) + "…" : text).append("'");
        }
        return sb.toString();
    }

    private static void put(ZipOutputStream zip, Set<String> names, String name, byte[] body) throws IOException {
        String n = name;
        for (int i = 2; !names.add(n); i++) {
            n = name.replaceFirst("(\\.[^.]+)$", "_" + i + "$1");
        }
        zip.putNextEntry(new ZipEntry(n));
        zip.write(body);
        zip.closeEntry();
    }

    static String base(String name) {
        String b = name == null ? "문서" : name.replaceFirst("\\.[A-Za-z0-9]+$", "");
        b = b.replaceAll("[\\\\/:*?\"<>|\\s]+", "_");
        return b.length() > 60 ? b.substring(0, 60) : b;
    }
}
