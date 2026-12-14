package kr.aicoschool.bid.notice;

import java.time.Instant;
import java.util.List;

/**
 * 출처마다 모양이 다른 응답을 한 가지 모양으로 맞춘 공고 한 건.
 * 수집기는 이것만 만들고, 저장·분류는 IngestService 가 한다.
 *
 * tags: 순위·필터용 표시. 정해 둔 말만 쓴다(Tags 참고). 예: "강원제한", "소액수의", "PQ".
 */
public record NoticeDraft(
        Source source,
        String sourceKey,
        String title,
        String organization,
        String demandOrg,
        String kind,
        String region,
        Instant postedAt,
        Instant deadlineAt,
        String detailUrl,
        Long amount,
        String raw,
        List<String> tags) {

    public NoticeDraft {
        tags = tags == null ? List.of() : List.copyOf(tags);
        // 공고기관과 수요기관이 같으면 수요기관은 비움(12-14 실제 수집: 나라장터·사전규격 대부분이 같음)
        if (demandOrg != null && demandOrg.equals(organization)) {
            demandOrg = null;
        }
    }
}
