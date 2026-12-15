package kr.aicoschool.bid.award;

import kr.aicoschool.bid.notice.Notice;
import kr.aicoschool.bid.notice.Source;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 써 낼 금액 참고(나라장터 공고만). 실제 예정가격은 복수예비가격 추첨으로 기초금액에서 몇 % 오르내리므로 어림값이다.
 *  - 기초 금액: 배정예산(asignBdgtAmt, 부가세 포함). 없으면 추정가격(presmptPrce)
 *  - 낙찰하한율(sucsfbidLwltRate): 이보다 낮게 쓰면 떨어지는 선 → 기초 금액 × 하한율
 *  - 같은 수요기관 지난 낙찰률 평균(모아 둔 낙찰 결과) → 기초 금액 × 평균 낙찰률
 */
@Service
public class PriceGuide {

    public record Guide(Long baseAmount, String baseLabel, BigDecimal lowerLimitRate, Long lowerLimitAmount,
                        String org, long orgAwards, BigDecimal orgAvgRate, Long orgAvgAmount) {
    }

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final AwardStore awards;

    public PriceGuide(AwardStore awards) {
        this.awards = awards;
    }

    public Guide of(Notice n, String raw) {
        if (n.getSource() != Source.G2B) {
            return null;
        }
        JsonNode r;
        try {
            r = JSON.readTree(raw == null ? "{}" : raw);
        } catch (RuntimeException e) {
            return null;
        }
        Long budget = number(r, "asignBdgtAmt");
        Long base = budget != null ? budget : (number(r, "presmptPrce") != null ? number(r, "presmptPrce") : n.getAmount());
        String baseLabel = budget != null ? "배정예산(부가세 포함)" : "추정가격";
        BigDecimal lower = decimal(r, "sucsfbidLwltRate");
        String org = n.getDemandOrg() != null ? n.getDemandOrg() : n.getOrganization();
        AwardStore.Stats s = org == null ? null : awards.stats(org);
        long count = s == null ? 0 : s.count();
        BigDecimal avg = s == null ? null : s.avgRate();
        if (base == null && count == 0) {
            return null;
        }
        return new Guide(base, baseLabel, lower, times(base, lower), org, count, avg, times(base, avg));
    }

    private static Long times(Long base, BigDecimal ratePercent) {
        if (base == null || ratePercent == null) {
            return null;
        }
        return BigDecimal.valueOf(base).multiply(ratePercent).divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP).longValue();
    }

    private static Long number(JsonNode r, String key) {
        BigDecimal d = decimal(r, key);
        return d == null || d.signum() <= 0 ? null : d.longValue();
    }

    private static BigDecimal decimal(JsonNode r, String key) {
        String s = r.path(key).asString("").replace(",", "").strip();
        if (s.isEmpty()) {
            return null;
        }
        try {
            return new BigDecimal(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
