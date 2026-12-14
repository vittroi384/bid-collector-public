package kr.aicoschool.bid.collect;

import kr.aicoschool.bid.notice.Notice;
import kr.aicoschool.bid.notice.NoticeDraft;
import kr.aicoschool.bid.notice.NoticeRepository;
import kr.aicoschool.bid.notice.Source;
import kr.aicoschool.bid.rule.Classifier;
import kr.aicoschool.bid.rule.KeywordRuleRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.*;

/**
 * 받은 공고를 저장하고 분류한다.
 * 같은 공고(출처 + 고유번호)는 새로 넣지 않고 고친다 → 몇 번을 다시 받아도 결과가 같다.
 * 출처 하나의 묶음은 한 트랜잭션: 중간에 실패하면 그 묶음은 통째로 안 들어간다.
 */
@Service
public class IngestService {

    public record Counts(int fetched, int inserted, int updated) {
    }

    private static final int CHUNK = 500;

    private final NoticeRepository notices;
    private final KeywordRuleRepository rules;
    private final Clock clock;

    public IngestService(NoticeRepository notices, KeywordRuleRepository rules, Clock clock) {
        this.notices = notices;
        this.rules = rules;
        this.clock = clock;
    }

    @Transactional
    public Counts ingest(List<NoticeDraft> drafts) {
        Instant now = clock.instant();
        Classifier classifier = new Classifier(rules.findAllByOrderByIdAsc());

        // 같은 묶음 안에 같은 공고가 두 번 오면(구간 겹침, 페이지 밀림) 뒤의 것만 쓴다
        Map<Source, Map<String, NoticeDraft>> bySource = new EnumMap<>(Source.class);
        for (NoticeDraft d : drafts) {
            bySource.computeIfAbsent(d.source(), s -> new LinkedHashMap<>()).put(d.sourceKey(), d);
        }

        int inserted = 0;
        int updated = 0;
        for (var entry : bySource.entrySet()) {
            List<String> keys = new ArrayList<>(entry.getValue().keySet());
            for (int i = 0; i < keys.size(); i += CHUNK) {
                List<String> part = keys.subList(i, Math.min(i + CHUNK, keys.size()));
                Map<String, Notice> existing = new HashMap<>();
                for (Notice n : notices.findBySourceAndSourceKeyIn(entry.getKey(), part)) {
                    existing.put(n.getSourceKey(), n);
                }
                List<Notice> toSave = new ArrayList<>();
                for (String key : part) {
                    NoticeDraft d = entry.getValue().get(key);
                    Notice n = existing.get(key);
                    if (n == null) {
                        n = Notice.from(d, now);
                        inserted++;
                    } else if (n.apply(d, now)) {
                        updated++;
                    }
                    Classifier.Result r = classifier.classify(d.title());
                    n.classify(r.categories(), r.excludedBy());
                    toSave.add(n);
                }
                notices.saveAll(toSave);
            }
        }
        return new Counts(drafts.size(), inserted, updated);
    }

    /** 키워드를 바꾼 뒤 이미 모은 공고에 다시 적용. 바뀐 공고 수를 돌려준다. */
    @Transactional
    public int reclassifyAll() {
        Classifier classifier = new Classifier(rules.findAllByOrderByIdAsc());
        int changed = 0;
        int page = 0;
        Slice<Notice> slice;
        do {
            slice = notices.findAll(PageRequest.of(page++, CHUNK));
            for (Notice n : slice) {
                Classifier.Result r = classifier.classify(n.getTitle());
                if (!r.categories().equals(n.getCategories()) || !Objects.equals(r.excludedBy(), n.getExcludedBy())) {
                    n.classify(r.categories(), r.excludedBy());
                    changed++;
                }
            }
        } while (slice.hasNext());
        return changed;
    }
}
