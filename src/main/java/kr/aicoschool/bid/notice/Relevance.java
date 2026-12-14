package kr.aicoschool.bid.notice;

import java.util.List;
import java.util.stream.Collectors;

/**
 * "우리 회사 관련 공고"의 정의는 여기 하나뿐이다(12-14 사용자: 열린 공고 대부분이 상관없는 공고).
 * 관련 = 제외 키워드에 안 걸렸고, 분야 키워드에 걸렸거나 강원제한·강원교육·강원 표시가 있는 공고.
 * 소액수의만 붙은 공고는 관련이 아니다(계약 방식일 뿐 분야가 아님).
 * 목록 기본값, 머리 요약(오늘·내일 마감·새 공고), 저장 검색, 엑셀, 일정 달력의 "관련 공고 마감"이 모두 이것을 쓴다.
 * 추천순 점수(RecommendationScore)는 따로다.
 */
public final class Relevance {

    /** 분야가 없어도 관련으로 보는 표시 */
    public static final List<String> TAGS = List.of(Tags.GANGWON_ONLY, Tags.GANGWON_EDU, Tags.GANGWON);

    /** notice 를 별칭 n 으로 읽는 SQL 조건(괄호까지). 표시 말은 Tags 상수라 따옴표가 들어가지 않는다. */
    public static final String SQL = "(n.excluded = false and (cardinality(n.categories) > 0 or n.tags && array["
            + TAGS.stream().map(t -> "'" + t + "'").collect(Collectors.joining(",")) + "]::text[]))";

    private Relevance() {
    }

    /** 자바에서 같은 판단(테스트·화면 밖 계산용). SQL 과 같은 규칙이어야 한다. */
    public static boolean of(boolean excluded, List<String> categories, List<String> tags) {
        return !excluded && (!categories.isEmpty() || tags.stream().anyMatch(TAGS::contains));
    }
}
