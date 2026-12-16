package kr.aicoschool.bid.ai;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import kr.aicoschool.bid.config.BidProperties;

/**
 * AI 호출 한 곳. 키 확인 → 이번 달 예산 확인 → 호출 → ai_usage 에 기록(실패도).
 * 판정(AiJudgeService)·초안(AiDraftService)은 이것만 부른다.
 */
@Service
public class AiService {

    private static final Logger log = LoggerFactory.getLogger(AiService.class);

    public static final String SCREEN = "screen";
    public static final String JUDGE = "judge";
    public static final String DRAFT = "draft";

    /** 화면·관리자용 요약. */
    public record Status(boolean enabled, boolean hwpTool, String screenModel, String deepModel, double monthCostUsd,
                         double monthlyBudgetUsd, long judgedToday, int judgePerDay) {
    }

    private final AiModel model;
    private final AiProperties props;
    private final AiUsageStore usage;
    private final HwpTool hwp;
    private final Clock clock;
    private final ZoneId zone;

    public AiService(AiModel model, AiProperties props, AiUsageStore usage, HwpTool hwp, Clock clock, BidProperties bid) {
        this.model = model;
        this.props = props;
        this.usage = usage;
        this.hwp = hwp;
        this.clock = clock;
        this.zone = bid.zone();
    }

    public boolean enabled() {
        return model.available();
    }

    public AiProperties props() {
        return props;
    }

    public Status status() {
        Instant now = clock.instant();
        boolean on = enabled();
        return new Status(on, on && hwp.available(), props.screenModel(), props.deepModel(),
                usage.costSince(monthStart(now)), props.monthlyBudgetUsd(), usage.callsSince(JUDGE, dayStart(now)),
                props.judgePerDay());
    }

    /** 오늘 남은 2차 판정 수. */
    public long judgeLeftToday() {
        return Math.max(0, props.judgePerDay() - usage.callsSince(JUDGE, dayStart(clock.instant())));
    }

    public <T> T ask(String purpose, String modelName, String system, String user, Long noticeId, long maxTokens, Class<T> type) {
        if (!enabled()) {
            throw new AiException("AI 키가 아직 없어요. 관리자가 서버 설정(BID_ANTHROPIC_API_KEY)에 넣어야 해요");
        }
        Instant now = clock.instant();
        double spent = usage.costSince(monthStart(now));
        if (props.monthlyBudgetUsd() > 0 && spent >= props.monthlyBudgetUsd()) {
            throw new AiException(String.format("이번 달 AI 예산(추정 $%.0f)을 다 써서 멈췄어요. 다음 달에 다시 켜지거나, 관리자가 예산을 올리면 돼요",
                    props.monthlyBudgetUsd()));
        }
        try {
            AiModel.Reply<T> r = model.call(modelName, system, user, maxTokens, type);
            double cost = props.cost(modelName, r.inputTokens(), r.outputTokens(), r.cacheReadTokens(), r.cacheWriteTokens());
            usage.add(clock.instant(), purpose, modelName, noticeId, r.inputTokens(), r.outputTokens(), r.cacheReadTokens(),
                    r.cacheWriteTokens(), cost, true, null);
            return r.value();
        } catch (AiException e) {
            usage.add(clock.instant(), purpose, modelName, noticeId, 0, 0, 0, 0, 0, false, e.getMessage());
            throw e;
        } catch (RuntimeException e) {
            log.warn("AI 호출 실패({}): {}", purpose, e.toString());
            usage.add(clock.instant(), purpose, modelName, noticeId, 0, 0, 0, 0, 0, false, e.toString());
            throw new AiException("AI 호출이 실패했어요. 잠시 뒤 다시 해 주세요", e);
        }
    }

    Instant monthStart(Instant now) {
        return now.atZone(zone).toLocalDate().withDayOfMonth(1).atStartOfDay(zone).toInstant();
    }

    Instant dayStart(Instant now) {
        return now.atZone(zone).toLocalDate().atStartOfDay(zone).toInstant();
    }
}
