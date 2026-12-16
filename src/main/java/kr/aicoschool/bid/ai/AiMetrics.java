package kr.aicoschool.bid.ai;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import io.micrometer.core.instrument.FunctionCounter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;

/**
 * AI 지표(Prometheus 이름). 값은 ai_usage 표에서 읽고 15초 동안 재사용한다(서버를 다시 켜도 누적이 이어짐).
 * - bid_ai_calls_total{purpose,outcome}        호출 수(outcome = ok / failed)
 * - bid_ai_tokens_total{purpose,kind}           토큰 누적(kind = input / output / cache_read / cache_write)
 * - bid_ai_cost_usd_total{purpose}              추정 금액 누적(달러)
 * - bid_ai_month_cost_usd / bid_ai_month_budget_usd   이번 달 추정 금액·예산
 * - bid_ai_enabled                              키가 있으면 1
 */
@Component
public class AiMetrics implements MeterBinder {

    private static final Logger log = LoggerFactory.getLogger(AiMetrics.class);
    static final Duration CACHE = Duration.ofSeconds(15);
    static final List<String> PURPOSES = List.of(AiService.SCREEN, AiService.JUDGE, AiService.DRAFT);

    private record Snapshot(Instant at, List<AiUsageStore.Totals> totals, double monthCost) {
    }

    private final AiUsageStore usage;
    private final AiService ai;
    private final Clock clock;
    private volatile Snapshot snap;

    public AiMetrics(AiUsageStore usage, AiService ai, Clock clock) {
        this.usage = usage;
        this.ai = ai;
        this.clock = clock;
    }

    @Override
    public void bindTo(MeterRegistry registry) {
        for (String p : PURPOSES) {
            FunctionCounter.builder("bid.ai.calls", this, m -> m.sum(p, true, t -> (double) t.calls()))
                    .description("AI 호출 수").tags("purpose", p, "outcome", "ok").register(registry);
            FunctionCounter.builder("bid.ai.calls", this, m -> m.sum(p, false, t -> (double) t.calls()))
                    .description("AI 호출 수").tags("purpose", p, "outcome", "failed").register(registry);
            FunctionCounter.builder("bid.ai.tokens", this, m -> m.sum(p, null, t -> (double) t.inputTokens()))
                    .description("AI 토큰 누적").tags("purpose", p, "kind", "input").register(registry);
            FunctionCounter.builder("bid.ai.tokens", this, m -> m.sum(p, null, t -> (double) t.outputTokens()))
                    .description("AI 토큰 누적").tags("purpose", p, "kind", "output").register(registry);
            FunctionCounter.builder("bid.ai.tokens", this, m -> m.sum(p, null, t -> (double) t.cacheReadTokens()))
                    .description("AI 토큰 누적").tags("purpose", p, "kind", "cache_read").register(registry);
            FunctionCounter.builder("bid.ai.tokens", this, m -> m.sum(p, null, t -> (double) t.cacheWriteTokens()))
                    .description("AI 토큰 누적").tags("purpose", p, "kind", "cache_write").register(registry);
            FunctionCounter.builder("bid.ai.cost.usd", this, m -> m.sum(p, null, AiUsageStore.Totals::costUsd))
                    .description("AI 추정 금액 누적(달러)").tag("purpose", p).register(registry);
        }
        Gauge.builder("bid.ai.month.cost.usd", this, m -> m.snapshot().monthCost())
                .description("이번 달 AI 추정 금액(달러)").register(registry);
        Gauge.builder("bid.ai.month.budget.usd", this, m -> m.ai.props().monthlyBudgetUsd())
                .description("이번 달 AI 예산(달러)").register(registry);
        Gauge.builder("bid.ai.enabled", this, m -> m.ai.enabled() ? 1.0 : 0.0)
                .description("AI 키가 있으면 1").register(registry);
    }

    private double sum(String purpose, Boolean ok, java.util.function.ToDoubleFunction<AiUsageStore.Totals> f) {
        double s = 0;
        for (AiUsageStore.Totals t : snapshot().totals()) {
            if (t.purpose().equals(purpose) && (ok == null || t.ok() == ok)) {
                s += f.applyAsDouble(t);
            }
        }
        return s;
    }

    private Snapshot snapshot() {
        Snapshot s = snap;
        Instant now = clock.instant();
        if (s == null || s.at().plus(CACHE).isBefore(now)) {
            try {
                s = new Snapshot(now, usage.totals(), usage.costSince(ai.monthStart(now)));
            } catch (RuntimeException e) {
                log.warn("AI 지표 읽기 실패: {}", e.toString());
                s = new Snapshot(now, List.of(), 0);
            }
            snap = s;
        }
        return s;
    }
}
