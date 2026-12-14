package kr.aicoschool.bid.deal;

import jakarta.persistence.*;

import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "deal")
public class Deal {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long noticeId;
    @Enumerated(EnumType.STRING)
    private DealStatus status;
    private Long assigneeId;
    private Long bidAmount;
    private LocalDate dueDate;
    private Long createdBy;
    private Instant createdAt;
    private Instant updatedAt;

    protected Deal() {
    }

    public Deal(long noticeId, Long assigneeId, Long createdBy, Instant now) {
        this.noticeId = noticeId;
        this.status = DealStatus.INTEREST;
        this.assigneeId = assigneeId;
        this.createdBy = createdBy;
        this.createdAt = now;
        this.updatedAt = now;
    }

    void moveTo(DealStatus to, Instant now) {
        this.status = to;
        this.updatedAt = now;
    }

    void edit(Long assigneeId, Long bidAmount, LocalDate dueDate, Instant now) {
        this.assigneeId = assigneeId;
        this.bidAmount = bidAmount;
        this.dueDate = dueDate;
        this.updatedAt = now;
    }

    void touch(Instant now) {
        this.updatedAt = now;
    }

    public Long getId() { return id; }
    public Long getNoticeId() { return noticeId; }
    public DealStatus getStatus() { return status; }
    public Long getAssigneeId() { return assigneeId; }
    public Long getBidAmount() { return bidAmount; }
    public LocalDate getDueDate() { return dueDate; }
    public Long getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
