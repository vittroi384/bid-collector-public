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
    private final kr.aicoschool.bid.company.CompanyProfileStore company;

    public IngestService(NoticeRepository notices, KeywordRuleRepository rules, Clock clock,
                         kr.aicoschool.bid.company.CompanyProfileStore company) {
        this.notices = notices;
        this.rules = rules;
        this.clock = clock;
        this.company = company;
    }

    @Transactional
    public Counts ingest(List<NoticeDraft> drafts) {
        Instant now = clock.instant();
        Classifier classifier = new Classifier(rules.findAllByOrderByIdAsc());
        var profile = company.get();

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
                    NoticeDraft d = withEligibility(entry.getValue().get(key), profile);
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

    /** 자격 판정 표시를 수집 표시에 더한다(원본에 면허·지역 제한이 붙어 온 나라장터 공고만 결과가 있음). */
    static NoticeDraft withEligibility(NoticeDraft d, kr.aicoschool.bid.company.CompanyProfile profile) {
        String tag = kr.aicoschool.bid.company.Eligibility.judge(d.raw(), profile).tag();
        List<String> tags = new ArrayList<>(d.tags());
        tags.removeAll(kr.aicoschool.bid.company.Eligibility.TAGS);
        if (tag != null) {
            tags.add(tag);
        }
        if (tags.equals(d.tags())) {
            return d;
        }
        return new NoticeDraft(d.source(), d.sourceKey(), d.title(), d.organization(), d.demandOrg(), d.kind(), d.region(),
                d.postedAt(), d.deadlineAt(), d.detailUrl(), d.amount(), d.raw(), tags);
    }

    /** 지금 키워드로 이 제목을 분류(숨김 풀 때 쓴다) */
    public Classifier.Result classifyNow(String title) {
        return new Classifier(rules.findAllByOrderByIdAsc()).classify(title);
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
                if (n.classify(r.categories(), r.excludedBy())) {
                    changed++;
                }
            }
        } while (slice.hasNext());
        return changed;
    }
}
