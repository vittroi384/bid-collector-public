package kr.aicoschool.bid.web;

import kr.aicoschool.bid.notice.Tags;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * 추천 점수. 규칙은 여기 한 곳에만 둔다(목록 정렬·화면의 추천 이유가 모두 이걸 쓴다).
 *
 * 공개판: 가중치는 예시 값. 실제 운영 값은 비공개.
 *
 * 표시(강원제한·강원교육·소액수의·강원·GICA·사전규격)와 분야 키워드가 붙을 때마다 점수를 더하고,
 * 고난도 방식은 빼고, 참가 자격(면허·참가 지역을 회사 정보와 맞춘 결과)이 맞으면 더하고 없으면 빼고, 마감이 지났으면 크게 빼서 맨 아래로 보낸다.
 * 강원제한·강원교육이면 강원(지역 사업)은 두 번 더하지 않는다. 강원교육 + 소액수의면 조금 더한다.
 *
 * 점수가 같으면 마감 가까운 것 → 새 공고 순(정렬은 NoticeQuery).
 */
public final class RecommendationScore {

    // 공개판: 가중치는 예시 값
    public static final int GANGWON_ONLY = 10;
    public static final int SMALL_CONTRACT = 10;
    public static final int GANGWON_EDU = 10;
    public static final int GANGWON_EDU_SMALL = 5;
    public static final int GANGWON = 10;
    public static final int GICA = 10;
    public static final int PRESPEC = 10;
    public static final int OUR_FIELD = 10;
    public static final int HARD = -10;
    public static final int CLOSED = -1000;
    public static final int ELIGIBLE = 10;
    public static final int INELIGIBLE = -30;

    public record Result(int points, List<String> reasons) {
    }

    private RecommendationScore() {
    }

    public static Result of(Collection<String> tags, Collection<String> categories, Instant deadlineAt, Instant now) {
        int points = 0;
        List<String> reasons = new ArrayList<>();
        if (tags.contains(Tags.GANGWON_ONLY)) {
            points += GANGWON_ONLY;
            reasons.add("강원 지역 제한");
        }
        if (tags.contains(Tags.GANGWON_EDU)) {
            points += GANGWON_EDU;
            reasons.add("강원 교육 기관 발주");
        }
        if (!tags.contains(Tags.GANGWON_ONLY) && !tags.contains(Tags.GANGWON_EDU) && tags.contains(Tags.GANGWON)) {
            // 강원제한·강원교육이면 이미 강원이라 두 번 더하지 않는다
            points += GANGWON;
            reasons.add("강원 사업");
        }
        if (tags.contains(Tags.SMALL_CONTRACT)) {
            points += SMALL_CONTRACT;
            reasons.add("소액 수의");
            if (tags.contains(Tags.GANGWON_EDU)) {
                points += GANGWON_EDU_SMALL;
                reasons.add("학교·교육청 소액 견적");
            }
        }
        if (tags.contains(Tags.GICA)) {
            points += GICA;
            reasons.add("GICA 공고");
        }
        if (tags.contains(Tags.PRESPEC)) {
            points += PRESPEC;
            reasons.add("사전규격 단계");
        }
        if (!categories.isEmpty()) {
            points += OUR_FIELD;
            reasons.add("우리 분야");
        }
        if (tags.contains(Tags.HARD)) {
            points += HARD;
            reasons.add("고난도 방식");
        }
        if (tags.contains(Tags.ELIGIBLE)) {
            points += ELIGIBLE;
            reasons.add("참가 자격 맞음");
        }
        if (tags.contains(Tags.INELIGIBLE)) {
            points += INELIGIBLE;
            reasons.add("참가 자격 없음");
        }
        if (deadlineAt != null && deadlineAt.isBefore(now)) {
            points += CLOSED;
            reasons.add("마감 지남");
        }
        return new Result(points, List.copyOf(reasons));
    }
}
