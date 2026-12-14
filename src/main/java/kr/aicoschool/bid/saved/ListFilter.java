package kr.aicoschool.bid.saved;

import kr.aicoschool.bid.notice.Source;
import kr.aicoschool.bid.web.NoticeQuery;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;
import java.util.List;

/**
 * 공고 목록 화면의 조건 그대로(notices.js 의 state). 저장 검색은 이 모양을 JSON 으로 저장하고,
 * 엑셀 내보내기는 같은 이름의 주소 값으로 받는다 → 화면에서 보던 목록과 같은 공고가 나온다.
 * 비운 값은 화면 기본값과 같다(마감 전 공고만, 제외·취소 숨김, 추천순, 본공고 나온 사전규격 숨김, 같은 공고 한 줄로).
 * hideLinkedPrespec·collapseDuplicates·relevantOnly 는 기본이 켜짐이라 false 를 그대로 둔다(끈 것을 기억하게).
 * relevantOnly: 우리 회사 관련 공고만(notice.Relevance). 이 값이 없던 때 저장한 검색도 관련 공고만으로 연다.
 */
public record ListFilter(String q, String sort, Boolean soon, Boolean mine, Boolean showClosed, Boolean hasDeal,
                         Boolean includeExcluded, Boolean includeCanceled, List<String> tag, List<String> category,
                         List<Source> source,
                         @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate deadlineFrom,
                         @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate deadlineTo,
                         Boolean hideLinkedPrespec, Boolean collapseDuplicates, Boolean relevantOnly) {

    /** relevantOnly 를 더하기 전 모양(비우면 기본값 = 관련 공고만). */
    public ListFilter(String q, String sort, Boolean soon, Boolean mine, Boolean showClosed, Boolean hasDeal,
                      Boolean includeExcluded, Boolean includeCanceled, List<String> tag, List<String> category,
                      List<Source> source, LocalDate deadlineFrom, LocalDate deadlineTo,
                      Boolean hideLinkedPrespec, Boolean collapseDuplicates) {
        this(q, sort, soon, mine, showClosed, hasDeal, includeExcluded, includeCanceled, tag, category, source,
                deadlineFrom, deadlineTo, hideLinkedPrespec, collapseDuplicates, null);
    }

    public static ListFilter empty() {
        return new ListFilter(null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);
    }

    /** 빈 칸 정리: 공백 글자·빈 목록을 null 로 바꿔 저장 모양을 하나로 맞춘다. */
    public ListFilter normalized() {
        return new ListFilter(blank(q), blank(sort), on(soon), on(mine), on(showClosed), on(hasDeal), on(includeExcluded),
                on(includeCanceled), list(tag), list(category), source == null || source.isEmpty() ? null : List.copyOf(source),
                deadlineFrom, deadlineTo, hideLinkedPrespec, collapseDuplicates, relevantOnly);
    }

    public boolean isMine() {
        return Boolean.TRUE.equals(mine);
    }

    /** 목록 검색 조건으로. "마감 임박"은 오늘부터 7일 안(화면과 같은 계산). */
    public NoticeQuery.Filter toQuery(LocalDate today, int page, int size) {
        LocalDate to = deadlineTo;
        if (Boolean.TRUE.equals(soon)) {
            LocalDate week = today.plusDays(7);
            to = to != null && to.isBefore(week) ? to : week;
        }
        NoticeQuery.Sort s;
        try {
            s = sort == null || sort.isBlank() ? NoticeQuery.Sort.RECOMMEND : NoticeQuery.Sort.valueOf(sort);
        } catch (IllegalArgumentException e) {
            s = NoticeQuery.Sort.RECOMMEND;
        }
        return new NoticeQuery.Filter(blank(q), nn(list(category)), nn(list(tag)), source == null ? List.of() : source,
                Boolean.TRUE.equals(includeExcluded), Boolean.TRUE.equals(includeCanceled), !Boolean.TRUE.equals(showClosed),
                deadlineFrom, to, isMine(), Boolean.TRUE.equals(hasDeal), s, page, size,
                !Boolean.FALSE.equals(hideLinkedPrespec), !Boolean.FALSE.equals(collapseDuplicates), !Boolean.FALSE.equals(relevantOnly));
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }

    private static Boolean on(Boolean b) {
        return Boolean.TRUE.equals(b) ? Boolean.TRUE : null;
    }

    private static List<String> list(List<String> in) {
        if (in == null) {
            return null;
        }
        List<String> out = in.stream().filter(x -> x != null && !x.isBlank()).map(String::strip).distinct().toList();
        return out.isEmpty() ? null : out;
    }

    private static List<String> nn(List<String> in) {
        return in == null ? List.of() : in;
    }
}
