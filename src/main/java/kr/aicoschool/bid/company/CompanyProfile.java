package kr.aicoschool.bid.company;

import java.time.Instant;
import java.util.List;

/**
 * 회사 정보(한 줄). 자격 판정(Eligibility), 제출 체크리스트 기본 서류, 메일 보고 받는 사람.
 * licenses: 나라장터 면허제한명 그대로("소프트웨어사업자/1468") 또는 이름("소프트웨어사업자")이나 코드("1468")만.
 * regions: 참가 가능 지역과 맞춰 볼 말("강원" → "강원특별자치도"에 맞음).
 */
public record CompanyProfile(List<String> licenses, List<String> regions, List<String> checklistTemplate,
                             List<String> reportRecipients, boolean dailyReport, boolean monthlyReport,
                             String updatedByName, Instant updatedAt) {

    public static CompanyProfile empty() {
        return new CompanyProfile(List.of(), List.of("강원"), List.of(), List.of(), false, false, null, null);
    }
}
