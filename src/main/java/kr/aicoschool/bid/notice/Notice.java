package kr.aicoschool.bid.notice;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@Entity
@Table(name = "notice")
public class Notice {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    private Source source;
    private String sourceKey;
    private String title;
    private String organization;
    private String demandOrg;
    private String kind;
    private String region;
    private Instant postedAt;
    private Instant deadlineAt;
    private String detailUrl;
    private Long amount;

    @JdbcTypeCode(SqlTypes.ARRAY)
    private List<String> categories = new ArrayList<>();
    @JdbcTypeCode(SqlTypes.ARRAY)
    private List<String> tags = new ArrayList<>();
    private boolean excluded;
    private String excludedBy;
    private String raw;
    private Instant firstSeenAt;
    private Instant lastSeenAt;
    private Instant updatedAt;

    protected Notice() {
    }

    public static Notice from(NoticeDraft d, Instant now) {
        Notice n = new Notice();
        n.source = d.source();
        n.sourceKey = d.sourceKey();
        n.firstSeenAt = now;
        n.apply(d, now);
        return n;
    }

    /** 받은 내용으로 덮어쓴다. 바뀐 게 있으면 true (정정 공고 감지용). */
    public boolean apply(NoticeDraft d, Instant now) {
        boolean changed = !Objects.equals(title, d.title())
                || !Objects.equals(organization, d.organization())
                || !Objects.equals(demandOrg, d.demandOrg())
                || !Objects.equals(kind, d.kind())
                || !Objects.equals(region, d.region())
                || !Objects.equals(postedAt, d.postedAt())
                || !Objects.equals(deadlineAt, d.deadlineAt())
                || !Objects.equals(detailUrl, d.detailUrl())
                || !Objects.equals(amount, d.amount())
                || !Objects.equals(tags, d.tags());
        title = d.title();
        organization = d.organization();
        demandOrg = d.demandOrg();
        kind = d.kind();
        region = d.region();
        postedAt = d.postedAt();
        deadlineAt = d.deadlineAt();
        detailUrl = d.detailUrl();
        amount = d.amount();
        tags = new ArrayList<>(d.tags());
        raw = d.raw();
        lastSeenAt = now;
        if (changed || updatedAt == null) {
            updatedAt = now;
        }
        return changed;
    }

    public void classify(List<String> categories, String excludedBy) {
        this.categories = new ArrayList<>(categories);
        this.excluded = excludedBy != null;
        this.excludedBy = excludedBy;
    }

    public Long getId() { return id; }
    public Source getSource() { return source; }
    public String getSourceKey() { return sourceKey; }
    public String getTitle() { return title; }
    public String getOrganization() { return organization; }
    public String getDemandOrg() { return demandOrg; }
    public String getKind() { return kind; }
    public String getRegion() { return region; }
    public Instant getPostedAt() { return postedAt; }
    public Instant getDeadlineAt() { return deadlineAt; }
    public String getDetailUrl() { return detailUrl; }
    public Long getAmount() { return amount; }
    public List<String> getCategories() { return categories; }
    public List<String> getTags() { return tags; }
    public boolean isExcluded() { return excluded; }
    public String getExcludedBy() { return excludedBy; }
    public Instant getFirstSeenAt() { return firstSeenAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
