package kr.aicoschool.bid.rule;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "keyword_rule")
public class KeywordRule {

    public enum Kind { EXCLUDE, CATEGORY }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    private Kind kind;
    private String category;
    private String word;
    private Instant createdAt;

    protected KeywordRule() {
    }

    public static KeywordRule exclude(String word) {
        return of(Kind.EXCLUDE, null, word);
    }

    public static KeywordRule category(String category, String word) {
        return of(Kind.CATEGORY, category, word);
    }

    private static KeywordRule of(Kind kind, String category, String word) {
        KeywordRule r = new KeywordRule();
        r.kind = kind;
        r.category = category;
        r.word = word.strip();
        r.createdAt = Instant.now();
        return r;
    }

    public Long getId() { return id; }
    public Kind getKind() { return kind; }
    public String getCategory() { return category; }
    public String getWord() { return word; }
}
