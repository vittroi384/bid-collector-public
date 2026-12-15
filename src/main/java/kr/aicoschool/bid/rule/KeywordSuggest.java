package kr.aicoschool.bid.rule;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.*;

/**
 * 키워드 추천: 어떤 말들(한 분야의 키워드, 예: "코딩")이 든 공고 제목에서 같이 자주 나오는 말을 고른다.
 * 점수 = 그 말이 든 제목에서 나온 횟수 × log(전체 제목 수 / 전체에서 나온 횟수) → 어디에나 나오는 말("용역")은 낮게.
 * 이미 키워드인 말, 그 말을 품은 말("코딩교육" — 이미 "코딩"으로 잡힘), 숫자가 든 말, 흔한 말은 뺀다.
 */
@RestController
public class KeywordSuggest {

    public record Suggestion(String word, int count) {
    }

    static final Set<String> STOP = Set.of("용역", "사업", "구매", "운영", "위탁", "제작", "관련", "위한", "대행", "추진", "지원",
            "물품", "입찰", "공고", "계약", "학교", "기관", "센터", "임차", "설치", "개선", "기타", "일반", "본사", "사전", "규격");

    private final JdbcTemplate jdbc;
    private final KeywordRuleRepository rules;

    public KeywordSuggest(JdbcTemplate jdbc, KeywordRuleRepository rules) {
        this.jdbc = jdbc;
        this.rules = rules;
    }

    @GetMapping("/api/keywords/suggest")
    public List<Suggestion> suggest(@RequestParam List<String> word) {
        List<String> words = word.stream().map(String::strip).filter(x -> x.length() >= 2).distinct().limit(50).toList();
        if (words.isEmpty()) {
            return List.of();
        }
        List<String> all = jdbc.queryForList("select title from notice where title is not null and first_seen_at > now() - interval '365 days'"
                + " order by id desc limit 30000", String.class);
        Set<String> existing = new HashSet<>();
        for (KeywordRule r : rules.findAllByOrderByIdAsc()) {
            existing.add(r.getWord().strip());
        }
        return rank(all, words, existing, 15);
    }

    static List<Suggestion> rank(List<String> titles, List<String> words, Set<String> existing, int limit) {
        Map<String, Integer> df = new HashMap<>();
        Map<String, Integer> inMatched = new HashMap<>();
        for (String t : titles) {
            Set<String> tokens = tokens(t);
            boolean match = words.stream().anyMatch(t::contains);
            for (String tok : tokens) {
                df.merge(tok, 1, Integer::sum);
                if (match) {
                    inMatched.merge(tok, 1, Integer::sum);
                }
            }
        }
        int n = Math.max(1, titles.size());
        record Scored(String word, int count, double score) {
        }
        List<Scored> out = new ArrayList<>();
        for (var e : inMatched.entrySet()) {
            String tok = e.getKey();
            if (e.getValue() < 2 || words.stream().anyMatch(w -> tok.contains(w) || w.contains(tok)) || existing.contains(tok) || STOP.contains(tok)) {
                continue;
            }
            out.add(new Scored(tok, e.getValue(), e.getValue() * Math.log((double) n / df.get(tok))));
        }
        out.sort(Comparator.comparingDouble(Scored::score).reversed().thenComparing(Scored::word));
        return out.stream().limit(limit).map(s -> new Suggestion(s.word(), s.count())).toList();
    }

    static Set<String> tokens(String title) {
        Set<String> out = new LinkedHashSet<>();
        for (String p : title.split("[^가-힣A-Za-z]+")) {
            if (p.length() >= 2 && p.length() <= 20) {
                out.add(p);
            }
        }
        return out;
    }
}
