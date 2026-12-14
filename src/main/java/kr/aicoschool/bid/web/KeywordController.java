package kr.aicoschool.bid.web;

import kr.aicoschool.bid.collect.IngestService;
import kr.aicoschool.bid.rule.KeywordRule;
import kr.aicoschool.bid.rule.KeywordRuleRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Locale;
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

    private final KeywordRuleRepository rules;
    private final IngestService ingest;

    public KeywordController(KeywordRuleRepository rules, IngestService ingest) {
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
        boolean dup = rules.findAll().stream().anyMatch(x -> x.getKind() == r.getKind()
                && java.util.Objects.equals(x.getCategory(), r.getCategory())
                && x.getWord().toLowerCase(Locale.ROOT).equals(word.toLowerCase(Locale.ROOT)));
        if (dup) {
            throw new ApiError(HttpStatus.CONFLICT, "이미 있는 키워드예요");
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

    /** 이미 모은 공고 전체에 지금 키워드를 다시 적용. 분류가 바뀐 공고 수를 준다. */
    @PostMapping("/reapply")
    public Map<String, Integer> reapply() {
        return Map.of("changed", ingest.reclassifyAll());
    }
}
