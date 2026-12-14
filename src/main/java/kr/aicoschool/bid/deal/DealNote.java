package kr.aicoschool.bid.deal;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "deal_note")
public class DealNote {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long dealId;
    private Long authorId;
    private String body;
    private Instant createdAt;

    protected DealNote() {
    }

    public DealNote(long dealId, long authorId, String body, Instant now) {
        this.dealId = dealId;
        this.authorId = authorId;
        this.body = body.strip();
        this.createdAt = now;
    }

    public Long getId() { return id; }
    public Long getDealId() { return dealId; }
    public Long getAuthorId() { return authorId; }
    public String getBody() { return body; }
    public Instant getCreatedAt() { return createdAt; }
}
