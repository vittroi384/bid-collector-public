package kr.aicoschool.bid.web;

import kr.aicoschool.bid.collect.IngestService;
import kr.aicoschool.bid.rule.Classifier;
import kr.aicoschool.bid.rule.KeywordRule;
import kr.aicoschool.bid.rule.KeywordRuleRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** 제외 키워드·분야 키워드. 바꾼 뒤 "다시 적용"을 눌러야 이미 모은 공고에 먹는다(다음 수집부터는 자동). */
@RestController
@RequestMapping("/api/keywords")
public class KeywordController {

    public record RuleView(long id, KeywordRule.Kind kind, String category, String word) {
        static RuleView of(KeywordRule r) {
            return new RuleView(r.getId(), r.getKind(), r.getCategory(), r.getWord());
        }
    }

    public record NewRule(KeywordRule.Kind kind, String category, String word) {
    }

    /** 키워드 미리 보기: 최근 공고 중 이 키워드로 새로 걸리는 수와 예시 제목 */
    public record Preview(int days, int scanned, int affected, int relevantAffected, List<String> examples) {
    }

    static final int PREVIEW_DAYS = 90;

    private final KeywordRuleRepository rules;
    private final IngestService ingest;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;
    private final java.time.Clock clock;

    public KeywordController(KeywordRuleRepository rules, IngestService ingest,
                             org.springframework.jdbc.core.JdbcTemplate jdbc, java.time.Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.rules = rules;
        this.ingest = ingest;
    }

    @GetMapping
    public List<RuleView> list() {
        return rules.findAllByOrderByIdAsc().stream().map(RuleView::of).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public RuleView create(@RequestBody NewRule body) {
        if (body.kind() == null) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "제외인지 분야인지 골라 주세요");
        }
        String word = body.word() == null ? "" : body.word().strip();
        if (word.isEmpty() || word.length() > 50) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "키워드를 50자 안으로 적어 주세요");
        }
        String category = body.category() == null ? "" : body.category().strip();
        if (body.kind() == KeywordRule.Kind.CATEGORY && (category.isEmpty() || category.length() > 30)) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "분야 이름을 30자 안으로 적어 주세요");
        }
        KeywordRule r = body.kind() == KeywordRule.Kind.EXCLUDE ? KeywordRule.exclude(word) : KeywordRule.category(category, word);
        // 분류는 띄어쓰기·대소문자를 무시하므로 "운영 대행"과 "운영대행"은 같은 키워드다(12-15)
        String norm = Classifier.normalize(word);
        var same = rules.findAll().stream().filter(x -> x.getKind() == r.getKind()
                && java.util.Objects.equals(x.getCategory(), r.getCategory())
                && Classifier.normalize(x.getWord()).equals(norm)).findFirst();
        if (same.isPresent()) {
            throw new ApiError(HttpStatus.CONFLICT, same.get().getWord().equalsIgnoreCase(word) ? "이미 있는 키워드예요"
                    : "띄어쓰기만 다른 \"" + same.get().getWord() + "\"가 이미 있어요. 띄어쓰기는 무시하고 찾아서 같은 키워드예요");
        }
        try {
            return RuleView.of(rules.saveAndFlush(r));
        } catch (DataIntegrityViolationException e) {
            throw new ApiError(HttpStatus.CONFLICT, "이미 있는 키워드예요");
        }
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id) {
        if (!rules.existsById(id)) {
            throw new ApiError(HttpStatus.NOT_FOUND, "이미 지워진 키워드예요");
        }
        rules.deleteById(id);
    }

    /**
     * 더하기 전에 미리 보기(12-15). 최근 {@value #PREVIEW_DAYS}일 공고 중
     * 분야 키워드: 지금 그 분야가 아닌데 새로 들어올 공고, 제외 키워드: 지금 목록에 보이는데 빠질 공고.
     */
    @GetMapping("/preview")
    public Preview preview(@RequestParam KeywordRule.Kind kind, @RequestParam(required = false) String category, @RequestParam String word) {
        String w = word.strip();
        if (w.isEmpty() || w.length() > 50) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "키워드를 50자 안으로 적어 주세요");
        }
        String cat = category == null ? "" : category.strip();
        Classifier one = new Classifier(List.of(kind == KeywordRule.Kind.EXCLUDE ? KeywordRule.exclude(w)
                : KeywordRule.category(cat.isEmpty() ? "?" : cat, w)));
        int[] scanned = {0}, affected = {0}, relevant = {0};
        List<String> examples = new java.util.ArrayList<>();
        jdbc.query("select title, categories, excluded from notice where first_seen_at > ? order by first_seen_at desc",
                rs -> {
                    scanned[0]++;
                    if (rs.getBoolean("excluded")) {
                        return;
                    }
                    String title = rs.getString("title");
                    var r = one.classify(title);
                    String[] cats = (String[]) rs.getArray("categories").getArray();
                    boolean hit = kind == KeywordRule.Kind.EXCLUDE ? r.excluded()
                            : !r.categories().isEmpty() && !java.util.Arrays.asList(cats).contains(cat);
                    if (hit) {
                        affected[0]++;
                        if (cats.length > 0) {
                            relevant[0]++;
                        }
                        if (examples.size() < 5) {
                            examples.add(title);
                        }
                    }
                },
                java.sql.Timestamp.from(clock.instant().minus(java.time.Duration.ofDays(PREVIEW_DAYS))));
        return new Preview(PREVIEW_DAYS, scanned[0], affected[0], relevant[0], examples);
    }

    /** 이미 모은 공고 전체에 지금 키워드를 다시 적용. 분류가 바뀐 공고 수를 준다. */
    @PostMapping("/reapply")
    public Map<String, Integer> reapply() {
        return Map.of("changed", ingest.reclassifyAll());
    }
}
