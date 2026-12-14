package kr.aicoschool.bid.collect.g2b;

import java.util.regex.Pattern;

/**
 * "강원교육" 표시 규칙: 공고기관이나 수요기관이 강원 교육 기관인가. 나라장터(G2bTagRules)·사전규격·강원 교육청 게시판이 같이 쓴다.
 *
 * 기관 하나(이름 + 기관코드)씩 본다. 하나라도 맞으면 강원교육:
 *   1. 기관코드가 78xxxxx·79xxxxx (7자리). 실데이터(12-14, 나라장터 9,620건)에서 이 코드를 가진 기관은 모두
 *      "강원특별자치도교육청 …"(도교육청 7801000, 지원청 78x2000·79x2000, 학교 78xxxxx)이었다. 다른 시도 교육청은 70~77·80~93.
 *      사전규격 원본에는 기관코드가 없어 이름만 본다.
 *   2. 이름에 "강원특별자치도교육청"·"강원도교육청"(직속기관 교육연수원·교육과학정보원 포함)
 *   3. 이름에 "강원"이 있고 "교육지원청"이 있다 (예: 강원특별자치도원주교육지원청)
 *   4. 이름에 "강원"이 있고 학교 이름(…초등학교·중학교·고등학교·특수학교, 끝이 "학교"인 낱말)이 있다.
 *      단 "대학교"로 끝나는 낱말만 있으면 아니다: 강원대학교·강원대학교병원·강원도립대학교는 강원교육이 아니다(12-14 정함).
 *      강원대학교사범대학부설고등학교는 고등학교라 강원교육이다.
 * 다른 시도의 "고성교육지원청"(경남) 같은 이름은 "강원"이 없어 빠진다.
 */
public final class GangwonEdu {

    private static final Pattern CODE = Pattern.compile("7[89]\\d{5}");
    private static final Pattern OFFICE = Pattern.compile("강원(특별자치)?도교육청");
    /** 끝이 "학교"인 낱말(공백·괄호·끝 앞). "학교급식지원센터"처럼 뒤에 말이 더 붙으면 학교가 아니다 */
    private static final Pattern SCHOOL = Pattern.compile("(\\S*)학교(?=[\\s)(]|$)");

    private GangwonEdu() {
    }

    /** 기관 하나가 강원 교육 기관인가. name·code 는 null 이어도 된다. */
    public static boolean matches(String name, String code) {
        if (code != null && CODE.matcher(code.strip()).matches()) {
            return true;
        }
        if (name == null || name.isBlank()) {
            return false;
        }
        if (OFFICE.matcher(name).find()) {
            return true;
        }
        if (!name.contains("강원")) {
            return false;
        }
        if (name.contains("교육지원청")) {
            return true;
        }
        var m = SCHOOL.matcher(name);
        while (m.find()) {
            if (!m.group(1).endsWith("대")) {   // "…대학교" 는 빼고
                return true;
            }
        }
        return false;
    }
}
