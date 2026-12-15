package kr.aicoschool.bid.rule;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 제목으로 제외 여부와 분야를 정한다. 규칙 묶음은 수집 한 번마다 DB 에서 새로 읽어 만든다
 * (화면에서 키워드를 바꾸면 다음 수집부터 바로 먹게).
 *
 * 비교 방식
 * - 띄어쓰기와 대소문자를 무시한다: "홍보 영상" 과 "홍보영상" 을 같게 본다.
 * - 영문으로만 된 키워드(AI 등)는 앞뒤가 영문자가 아닐 때만 맞는다: "AI교육" 은 맞고 "Mail" 은 안 맞는다.
 * - 2글자 이하 한글 키워드는 띄어쓰기를 건너서는 안 맞는다: "진로" 는 "강진 로컬" 에 안 맞고 "진로교육" 에는 맞는다(12-15).
 * - 제외가 분야보다 먼저다: "AI교육장 청소 용역" 은 제외.
 */
public final class Classifier {

    public record Result(List<String> categories, String excludedBy) {
        public boolean excluded() {
            return excludedBy != null;
        }
    }

    private record Rule(String category, String word, String normalized, boolean asciiOnly, boolean shortWord) {
    }

    private final List<Rule> excludes = new ArrayList<>();
    private final List<Rule> categories = new ArrayList<>();

    public Classifier(List<KeywordRule> rules) {
        for (KeywordRule r : rules) {
            String norm = normalize(r.getWord());
            if (norm.isEmpty()) {
                continue;
            }
            boolean ascii = norm.chars().allMatch(c -> c < 128);
            Rule rule = new Rule(r.getCategory(), r.getWord(), norm, ascii, !ascii && norm.length() <= SHORT);
            (r.getKind() == KeywordRule.Kind.EXCLUDE ? excludes : categories).add(rule);
        }
    }

    public Result classify(String title) {
        String text = normalize(title == null ? "" : title);
        String spaced = title == null ? "" : title.toLowerCase(Locale.ROOT);
        for (Rule r : excludes) {
            if (matches(text, spaced, r)) {
                return new Result(List.of(), r.word());
            }
        }
        Set<String> found = new LinkedHashSet<>();
        for (Rule r : categories) {
            if (matches(text, spaced, r)) {
                found.add(r.category());
            }
        }
        return new Result(List.copyOf(found), null);
    }

    public static String normalize(String s) {
        return s.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
    }

    /** 이 글자 수 이하 한글 키워드는 띄어쓰기를 건너서 맞추지 않는다 */
    static final int SHORT = 2;

    private static boolean matches(String text, String spaced, Rule r) {
        if (r.shortWord()) {
            return spaced.contains(r.normalized());
        }
        if (!r.asciiOnly()) {
            return text.contains(r.normalized());
        }
        int from = 0;
        while (true) {
            int i = text.indexOf(r.normalized(), from);
            if (i < 0) {
                return false;
            }
            int end = i + r.normalized().length();
            boolean leftOk = i == 0 || !isAsciiLetter(text.charAt(i - 1));
            boolean rightOk = end == text.length() || !isAsciiLetter(text.charAt(end));
            if (leftOk && rightOk) {
                return true;
            }
            from = i + 1;
        }
    }

    private static boolean isAsciiLetter(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
    }
}
