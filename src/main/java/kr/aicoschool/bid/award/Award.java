package kr.aicoschool.bid.award;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * 낙찰 결과 한 줄(award 표). 나라장터 낙찰정보서비스 낙찰 목록의 한 건.
 * 같은 공고번호라도 차수(재공고)·분류번호(분할 발주)·재입찰번호가 다르면 따로 센다.
 */
public record Award(String bidNtceNo, String bidNtceOrd, String bidClsfcNo, String rbidNo, String division,
                    String title, String demandOrg, String demandOrgCode, String winner, String winnerBizno,
                    Long amount, BigDecimal rate, Integer bidders, Instant openedAt, LocalDate finalDate,
                    Instant registeredAt, String raw) {
}
