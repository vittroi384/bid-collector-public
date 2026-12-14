package kr.aicoschool.bid.deal;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "deal_status_history")
public class DealStatusHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long dealId;
    @Enumerated(EnumType.STRING)
    private DealStatus fromStatus;
    @Enumerated(EnumType.STRING)
    private DealStatus toStatus;
    private Long changedBy;
    private Instant changedAt;

    protected DealStatusHistory() {
    }

    public DealStatusHistory(long dealId, DealStatus from, DealStatus to, Long changedBy, Instant at) {
        this.dealId = dealId;
        this.fromStatus = from;
        this.toStatus = to;
        this.changedBy = changedBy;
        this.changedAt = at;
    }

    public Long getId() { return id; }
    public Long getDealId() { return dealId; }
    public DealStatus getFromStatus() { return fromStatus; }
    public DealStatus getToStatus() { return toStatus; }
    public Long getChangedBy() { return changedBy; }
    public Instant getChangedAt() { return changedAt; }
}
