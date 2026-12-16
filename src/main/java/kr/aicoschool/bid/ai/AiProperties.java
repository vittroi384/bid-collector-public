package kr.aicoschool.bid.ai;

import java.util.List;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * bid.ai.*: 키가 비면 AI 기능 전부 꺼짐.
 * prices: 모델별 100만 토큰당 달러 [입력, 출력, 캐시 읽기, 캐시 쓰기]. 화면·예산용 추정값(실제 청구는 Claude 콘솔).
 */
@ConfigurationProperties("bid.ai")
public record AiProperties(String apiKey, String screenModel, String deepModel, int judgePerDay, double monthlyBudgetUsd,
                           Map<String, List<Double>> prices) {

    public boolean hasKey() {
        return apiKey != null && !apiKey.isBlank();
    }

    /** 추정 금액(달러). 단가표에 없는 모델은 0. */
    public double cost(String model, long in, long out, long cacheRead, long cacheWrite) {
        List<Double> p = prices == null ? null : prices.get(model);
        if (p == null || p.size() < 4) {
            return 0;
        }
        return (in * p.get(0) + out * p.get(1) + cacheRead * p.get(2) + cacheWrite * p.get(3)) / 1_000_000.0;
    }
}
