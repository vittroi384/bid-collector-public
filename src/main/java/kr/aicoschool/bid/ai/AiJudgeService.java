package kr.aicoschool.bid.ai;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;

import kr.aicoschool.bid.collect.AfterCollect;
import kr.aicoschool.bid.notice.Notice;
import kr.aicoschool.bid.notice.NoticeRepository;

/**
 * AI 공고 판정. 수집이 끝날 때마다(AfterCollect) 돈다. 키가 없으면 아무것도 안 한다.
 * 1차(screen): 최근 3일 새 공고 중 제외·숨김·마감 지난 것 빼고, 25건씩 묶어 제목·기관·분류만 보고 거른다(싼 모델).
 * 2차(judge): 1차를 통과한 것만, 첨부 공고문까지 읽고 점수·이유·맞는 점·위험(깊은 모델). 하루 상한·한 번에 10건.
 * 실패해도 수집에는 영향 없음. 못 한 것은 다음 수집 때 다시 시도한다.
 */
@Service
public class AiJudgeService implements AfterCollect {

    private static final Logger log = LoggerFactory.getLogger(AiJudgeService.class);
    static final int SCREEN_BATCH = 25;
    static final int SCREEN_PER_RUN = 200;
    static final int JUDGE_PER_RUN = 10;
    static final int DOC_CHARS = 60_000;

    public record ScreenItem(@JsonPropertyDescription("공고 번호(입력의 id 그대로)") long id,
                             @JsonPropertyDescription("우리 회사가 검토해 볼 만하면 true") boolean pass,
                             @JsonPropertyDescription("한 줄 이유(30자 안팎)") String reason) {
    }

    public record ScreenAnswer(List<ScreenItem> items) {
    }

    public record JudgeAnswer(@JsonPropertyDescription("0~100. 우리 회사가 따낼 만하고 할 수 있는 정도") int score,
                              @JsonPropertyDescription("추천 / 검토 / 제외 중 하나") String verdict,
                              @JsonPropertyDescription("판단 이유 2~3문장") String reason,
                              @JsonPropertyDescription("우리 회사와 맞는 점(짧게, 0~4개)") List<String> fit,
                              @JsonPropertyDescription("걸리는 점·자격 조건·위험(짧게, 0~4개)") List<String> risks) {
    }

    private final AiService ai;
    private final AiContext context;
    private final DocReader docs;
    private final NoticeRepository notices;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public AiJudgeService(AiService ai, AiContext context, DocReader docs, NoticeRepository notices, JdbcTemplate jdbc,
                          Clock clock) {
        this.ai = ai;
        this.context = context;
        this.docs = docs;
        this.notices = notices;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Override
    public void afterCollect() {
        if (!ai.enabled()) {
            return;
        }
        try {
            screenNew();
            judgePassed();
        } catch (AiException e) {
            log.warn("AI 판정 멈춤: {}", e.getMessage());
        }
    }

    /** 1차: 아직 안 본 최근 공고를 묶어서 거른다. 몇 건 했는지. */
    int screenNew() {
        Instant now = clock.instant();
        List<Long> ids = jdbc.queryForList("""
                select n.id from notice n
                where not exists (select 1 from notice_ai a where a.notice_id = n.id)
                  and not n.excluded and n.hidden_by is null
                  and (n.deadline_at is null or n.deadline_at > ?)
                  and n.first_seen_at >= ?
                order by n.first_seen_at desc limit ?""", Long.class,
                Timestamp.from(now), Timestamp.from(now.minus(Duration.ofDays(3))), SCREEN_PER_RUN);
        int done = 0;
        String system = context.screenSystem();
        for (int i = 0; i < ids.size(); i += SCREEN_BATCH) {
            List<Notice> batch = notices.findAllById(ids.subList(i, Math.min(ids.size(), i + SCREEN_BATCH)));
            StringBuilder sb = new StringBuilder("아래 공고들을 하나씩 판단해 줘. 모든 id 에 답해.\n");
            for (Notice n : batch) {
                sb.append("\nid=").append(n.getId()).append(" | ").append(n.getTitle())
                        .append(" | 기관: ").append(nz(n.getOrganization()))
                        .append(n.getDemandOrg() == null ? "" : " / 수요: " + n.getDemandOrg())
                        .append(" | 종류: ").append(nz(n.getKind()))
                        .append(n.getRegion() == null ? "" : " | 지역: " + n.getRegion())
                        .append(n.getAmount() == null ? "" : " | 금액: " + n.getAmount() + "원")
                        .append(n.getCategories().isEmpty() ? "" : " | 분야: " + String.join(",", n.getCategories()));
            }
            ScreenAnswer a = ai.ask(AiService.SCREEN, ai.props().screenModel(), system, sb.toString(), null, 8000, ScreenAnswer.class);
            Map<Long, ScreenItem> byId = a.items() == null ? Map.of()
                    : a.items().stream().collect(Collectors.toMap(ScreenItem::id, Function.identity(), (x, y) -> x));
            Instant at = clock.instant();
            for (Notice n : batch) {
                ScreenItem s = byId.get(n.getId());
                if (s == null) {
                    continue;   // 답에서 빠진 공고는 다음 수집 때 다시
                }
                jdbc.update("""
                        insert into notice_ai (notice_id, screened_at, screen_pass, screen_reason, model) values (?, ?, ?, ?, ?)
                        on conflict (notice_id) do nothing""",
                        n.getId(), Timestamp.from(at), s.pass(), cut(s.reason(), 200), ai.props().screenModel());
                done++;
            }
        }
        return done;
    }

    /** 2차: 1차 통과·아직 점수 없는 것. 하루 상한 안에서. 몇 건 했는지. */
    int judgePassed() {
        long left = Math.min(JUDGE_PER_RUN, ai.judgeLeftToday());
        if (left <= 0) {
            return 0;
        }
        List<Long> ids = jdbc.queryForList("""
                select a.notice_id from notice_ai a join notice n on n.id = a.notice_id
                where a.screen_pass and a.judged_at is null and not n.excluded and n.hidden_by is null
                  and (n.deadline_at is null or n.deadline_at > ?)
                order by n.first_seen_at desc limit ?""", Long.class, Timestamp.from(clock.instant()), left);
        int done = 0;
        for (Long id : ids) {
            judge(id);
            done++;
        }
        return done;
    }

    /** 공고 한 건 깊은 판정(화면의 "AI 판정" 버튼도 이것). 1차를 안 거친 공고면 1차 칸은 통과로 적는다. */
    public void judge(long noticeId) {
        Notice n = notices.findById(noticeId).orElseThrow(() -> new AiException("없는 공고예요"));
        String raw = jdbc.queryForObject("select raw from notice where id = ?", String.class, noticeId);
        DocReader.Read doc = docs.firstNoticeText(DocReader.attachments(n.getSource(), raw), DOC_CHARS);
        StringBuilder sb = new StringBuilder();
        sb.append("공고 제목: ").append(n.getTitle())
                .append("\n기관: ").append(nz(n.getOrganization()))
                .append(n.getDemandOrg() == null ? "" : "\n수요기관: " + n.getDemandOrg())
                .append("\n종류: ").append(nz(n.getKind()))
                .append(n.getRegion() == null ? "" : "\n지역: " + n.getRegion())
                .append(n.getAmount() == null ? "" : "\n금액: " + n.getAmount() + "원")
                .append(n.getDeadlineAt() == null ? "" : "\n마감: " + n.getDeadlineAt())
                .append(n.getCategories().isEmpty() ? "" : "\n분야: " + String.join(",", n.getCategories()));
        if (doc != null) {
            sb.append("\n\n<공고문 이름=\"").append(doc.name()).append("\"").append(doc.truncated() ? " 앞부분만" : "")
                    .append(">\n").append(doc.text()).append("\n</공고문>");
        } else {
            sb.append("\n\n(공고문 첨부를 읽지 못했어. 위 정보만으로 판단하고, 그 점을 위험에 적어.)");
        }
        JudgeAnswer a = ai.ask(AiService.JUDGE, ai.props().deepModel(), context.judgeSystem(), sb.toString(), noticeId, 8000,
                JudgeAnswer.class);
        Instant at = clock.instant();
        int score = Math.max(0, Math.min(100, a.score()));
        String verdict = List.of("추천", "검토", "제외").contains(a.verdict()) ? a.verdict() : score >= 70 ? "추천" : score >= 40 ? "검토" : "제외";
        jdbc.update("""
                insert into notice_ai (notice_id, screened_at, screen_pass, judged_at, score, verdict, reason, fit, risks, doc_name, model)
                values (?, ?, true, ?, ?, ?, ?, ?, ?, ?, ?)
                on conflict (notice_id) do update set judged_at = excluded.judged_at, score = excluded.score,
                    verdict = excluded.verdict, reason = excluded.reason, fit = excluded.fit, risks = excluded.risks,
                    doc_name = excluded.doc_name, model = excluded.model""",
                ps -> {
                    var c = ps.getConnection();
                    ps.setLong(1, noticeId);
                    ps.setTimestamp(2, Timestamp.from(at));
                    ps.setTimestamp(3, Timestamp.from(at));
                    ps.setInt(4, score);
                    ps.setString(5, verdict);
                    ps.setString(6, cut(a.reason(), 1000));
                    ps.setArray(7, c.createArrayOf("text", trimList(a.fit()).toArray()));
                    ps.setArray(8, c.createArrayOf("text", trimList(a.risks()).toArray()));
                    ps.setString(9, doc == null ? null : cut(doc.name(), 300));
                    ps.setString(10, ai.props().deepModel());
                });
    }

    private static List<String> trimList(List<String> l) {
        List<String> out = new ArrayList<>();
        if (l != null) {
            for (String s : l) {
                if (s != null && !s.isBlank() && out.size() < 6) {
                    out.add(cut(s.strip(), 200));
                }
            }
        }
        return out;
    }

    static String cut(String s, int max) {
        return s == null ? null : s.length() > max ? s.substring(0, max) : s;
    }

    private static String nz(String s) {
        return s == null ? "-" : s;
    }
}
