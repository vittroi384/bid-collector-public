package kr.aicoschool.bid.collect.g2b;

import kr.aicoschool.bid.collect.Parse;
import kr.aicoschool.bid.notice.Tags;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;

/**
 * 나라장터 응답 한 건에서 계약 방식 표시를 뽑는다 (docs/sources-extra.md A-2).
 * 실제 용역 목록 응답(2026-12-14)에서 필드가 있는 것 확인: cntrctCnclsMthdNm "수의계약",
 * sucsfbidMthdNm "소액수의견적-소액수의견적(2인 이상 견적 제출)", dsgntCmptYn "N", pqEvalYn·tpEvalYn "" (빈 값), intrbidYn "N".
 * Y 일 때의 값 모양("Y")과 "협상"·"지명경쟁" 문구는 실제로 본 적 없음 [미확인].
 *
 * 소액수의 (SMALL_CONTRACT):
 *   - cntrctCnclsMthdNm(계약체결방법명)에 "수의"가 있다 (예: "수의계약")
 *   - 또는 sucsfbidMthdNm(낙찰방법명)에 "소액수의"가 있다 (예: "소액수의견적(2인 이상 견적 제출)-…")
 * 고난도 (HARD), 하나라도 맞으면:
 *   - pqEvalYn = Y (PQ 사전심사)
 *   - dsgntCmptYn = Y, 또는 계약체결방법명에 "지명경쟁"
 *   - tpEvalYn = Y (TP 기술평가)
 *   - 계약체결방법명이나 낙찰방법명에 "협상" (협상에 의한 계약)
 *   - intrbidYn = Y (국제입찰: 큰 사업)
 * GICA: ntceInsttCd 나 dminsttCd 가 B554784.
 *   [미확인] GICA 누리집의 나라장터 링크(instCd=B554784)에서 본 코드. 응답의 기관코드 필드에 이 값이 그대로 오는지는 실제 응답으로 확인할 것.
 * 강원교육: 공고기관(ntceInsttNm·ntceInsttCd)이나 수요기관(dminsttNm·dminsttCd)이 강원 교육 기관 → GangwonEdu.
 */
final class G2bTagRules {

    static final String GICA_CODE = "B554784";

    private G2bTagRules() {
    }

    static List<String> tags(JsonNode item) {
        String contract = orEmpty(Parse.text(item, "cntrctCnclsMthdNm"));
        String award = orEmpty(Parse.text(item, "sucsfbidMthdNm"));
        List<String> tags = new ArrayList<>();
        if (contract.contains("수의") || award.contains("소액수의")) {
            tags.add(Tags.SMALL_CONTRACT);
        }
        if (yes(item, "pqEvalYn") || yes(item, "dsgntCmptYn") || contract.contains("지명경쟁")
                || yes(item, "tpEvalYn") || contract.contains("협상") || award.contains("협상")
                || yes(item, "intrbidYn")) {
            tags.add(Tags.HARD);
        }
        if (GICA_CODE.equals(Parse.text(item, "ntceInsttCd")) || GICA_CODE.equals(Parse.text(item, "dminsttCd"))) {
            tags.add(Tags.GICA);
        }
        if (GangwonEdu.matches(Parse.text(item, "ntceInsttNm"), Parse.text(item, "ntceInsttCd"))
                || GangwonEdu.matches(Parse.text(item, "dminsttNm"), Parse.text(item, "dminsttCd"))) {
            tags.add(Tags.GANGWON_EDU);
        }
        return tags;
    }

    private static boolean yes(JsonNode item, String field) {
        return "Y".equalsIgnoreCase(Parse.text(item, field));
    }

    private static String orEmpty(String s) {
        return s == null ? "" : s;
    }
}
