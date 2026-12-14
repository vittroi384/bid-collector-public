package kr.aicoschool.bid.collect;

import jakarta.persistence.*;
import kr.aicoschool.bid.notice.Source;

import java.time.Instant;

@Entity
@Table(name = "collection_run")
public class CollectionRun {

    public enum Status { RUNNING, SUCCESS, FAILED, SKIPPED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    private Source source;
    @Enumerated(EnumType.STRING)
    private Status status;
    private Instant windowFrom;
    private Instant windowTo;
    private int fetched;
    private int inserted;
    private int updated;
    private String message;
    private Instant startedAt;
    private Instant finishedAt;

    protected CollectionRun() {
    }

    public static CollectionRun start(Source source, CollectWindow window, Instant now) {
        CollectionRun r = new CollectionRun();
        r.source = source;
        r.status = Status.RUNNING;
        r.windowFrom = window == null ? null : window.from();
        r.windowTo = window == null ? null : window.to();
        r.startedAt = now;
        return r;
    }

    public void succeed(int fetched, int inserted, int updated, Instant now) {
        this.status = Status.SUCCESS;
        this.fetched = fetched;
        this.inserted = inserted;
        this.updated = updated;
        this.finishedAt = now;
    }

    public void fail(String message, Instant now) {
        this.status = Status.FAILED;
        this.message = message;
        this.finishedAt = now;
    }

    public void skip(String message, Instant now) {
        this.status = Status.SKIPPED;
        this.message = message;
        this.finishedAt = now;
    }

    public Long getId() { return id; }
    public Source getSource() { return source; }
    public Status getStatus() { return status; }
    public Instant getWindowFrom() { return windowFrom; }
    public Instant getWindowTo() { return windowTo; }
    public int getFetched() { return fetched; }
    public int getInserted() { return inserted; }
    public int getUpdated() { return updated; }
    public String getMessage() { return message; }
    public Instant getStartedAt() { return startedAt; }
    public Instant getFinishedAt() { return finishedAt; }
}
