package kr.aicoschool.bid.link;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 여러 출처에 올라온 같은 공고인지 판단하는 규칙. 잘못 묶는 것이 놓치는 것보다 나쁘므로 보수적으로:
 * 1. 출처가 달라야 한다(같은 출처 안의 비슷한 제목은 서로 다른 공고 — 예: 운영기관마다 따로 올린 "청년일자리도약장려금").
 * 2. 제목을 정규화(꺾쇠·괄호 안, 연도, "공고·모집·안내" 같은 말, 기호·띄어쓰기 제거)한 뒤
 *    두 글자 묶음 겹침(Dice)이 0.8 이상. 정규화한 제목이 6글자 미만이면 판단하지 않는다.
 * 3. 제목 안 숫자(연도 뺀 것: 1차·2차, 6기 등)가 같아야 한다.
 * 4. 기관이 겹쳐야 한다: 공고기관·수요기관 이름(법인 표시·"장관" 등 떼고) 중 하나가 같거나 한쪽이 다른 쪽을 품는다.
 *    "공공기관·민간·직접수행·기초자치단체" 같은 기관 유형 말은 기관으로 치지 않는다.
 * 5. 마감: 둘 다 있으면 36시간(하루 + 시각 차이) 안이어야 한다. 한쪽이라도 없으면 제목 겹침 0.85 이상일 때만.
 */
public final class DuplicateRules {

    static final double MIN_SIMILARITY = 0.8;
    static final double MIN_SIMILARITY_NO_DEADLINE = 0.85;
    static final int MIN_TITLE_LENGTH = 6;

    /** 묶기 판단에 쓰는 공고의 가벼운 모양 */
    public record Item(long id, String source, String title, String organization, String demandOrg, Instant deadline) {
    }

    private static final Pattern BRACKETS = Pattern.compile("\\[[^\\]]*]|\\([^)]*\\)|【[^】]*】|<[^>]*>|〈[^〉]*〉|（[^）]*）");
    private static final Pattern YEAR = Pattern.compile("(?<!\\d)(19|20)\\d{2}\\s*년?\\s*도?|(?<!\\d)\\d{2}\\s*년(?!\\s*차)\\s*도?");
    private static final Pattern NOISE = Pattern.compile("재공고|수정|공고|모집|안내|공모");
    private static final Pattern NON_WORD = Pattern.compile("[^0-9A-Za-z가-힣]");
    private static final Pattern NUMBER = Pattern.compile("\\d+");
    private static final Pattern ORG_NOISE = Pattern.compile("\\((재|사|주|유)\\)|주식회사|재단법인|사단법인|장관$|[^0-9A-Za-z가-힣]");
    static final Set<String> ORG_TYPES = Set.of("공공기관", "민간", "지자체", "직접수행", "기초자치단체", "광역자치단체", "대학",
            "기타", "공기업", "준정부기관", "연구기관", "기업", "중앙부처");

    private DuplicateRules() {
    }

    /** "[강원] 2026년 ○○ 지원사업 모집 공고(수정)" → "○○지원사업" (소문자) */
    public static String normalizeTitle(String title) {
        if (title == null) {
            return "";
        }
        String t = BRACKETS.matcher(title).replaceAll(" ");
        t = t.replace("「", "").replace("」", "").replace("『", "").replace("』", "");
        t = YEAR.matcher(t).replaceAll(" ");
        t = NON_WORD.matcher(t).replaceAll("");
        t = NOISE.matcher(t).replaceAll("");
        return t.toLowerCase(Locale.ROOT);
    }

    public static Set<String> orgKeys(String... orgs) {
        Set<String> out = new LinkedHashSet<>();
        for (String o : orgs) {
            if (o == null) {
                continue;
            }
            String k = ORG_NOISE.matcher(o.strip()).replaceAll("");
            if (k.length() >= 2 && !ORG_TYPES.contains(k)) {
                out.add(k);
            }
        }
        return out;
    }

    static boolean orgsOverlap(Set<String> a, Set<String> b) {
        for (String x : a) {
            for (String y : b) {
                String shorter = x.length() <= y.length() ? x : y;
                String longer = shorter == x ? y : x;
                if (x.equals(y) || (shorter.length() >= 4 && longer.contains(shorter))) {
                    return true;
                }
            }
        }
        return false;
    }

    static Set<String> bigrams(String s) {
        Set<String> out = new HashSet<>();
        for (int i = 0; i + 2 <= s.length(); i++) {
            out.add(s.substring(i, i + 2));
        }
        return out;
    }

    static double dice(Set<String> a, Set<String> b) {
        if (a.isEmpty() || b.isEmpty()) {
            return 0;
        }
        int common = 0;
        for (String x : a) {
            if (b.contains(x)) common++;
        }
        return 2.0 * common / (a.size() + b.size());
    }

    static List<String> numbers(String normalized) {
        List<String> out = new ArrayList<>();
        Matcher m = NUMBER.matcher(normalized);
        while (m.find()) {
            out.add(m.group().replaceFirst("^0+(?=\\d)", ""));
        }
        Collections.sort(out);
        return out;
    }

    /** 두 공고가 같은 공고인지(위 규칙 1~5). */
    public static boolean same(Item a, Item b) {
        return same(new Prepared(a), new Prepared(b));
    }

    /** 정규화 결과를 미리 계산해 둔 모양(묶기 때 여러 번 비교하므로). */
    static final class Prepared {
        final Item item;
        final String title;
        final Set<String> grams;
        final List<String> numbers;
        final Set<String> orgs;

        Prepared(Item item) {
            this.item = item;
            this.title = normalizeTitle(item.title());
            this.grams = bigrams(title);
            this.numbers = numbers(title);
            this.orgs = orgKeys(item.organization(), item.demandOrg());
        }

        boolean usable() {
            return title.length() >= MIN_TITLE_LENGTH && !orgs.isEmpty();
        }
    }

    static boolean same(Prepared a, Prepared b) {
        if (a.item.source().equals(b.item.source()) || !a.usable() || !b.usable()) {
            return false;
        }
        if (!a.numbers.equals(b.numbers) || !orgsOverlap(a.orgs, b.orgs)) {
            return false;
        }
        double sim = a.title.equals(b.title) ? 1.0 : dice(a.grams, b.grams);
        Instant da = a.item.deadline();
        Instant db = b.item.deadline();
        if (da != null && db != null) {
            return sim >= MIN_SIMILARITY && Duration.between(da, db).abs().compareTo(Duration.ofHours(36)) <= 0;
        }
        return sim >= MIN_SIMILARITY_NO_DEADLINE;
    }
}
