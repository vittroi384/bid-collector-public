package kr.aicoschool.bid.link;

import kr.aicoschool.bid.award.AwardStore;
import kr.aicoschool.bid.notice.Notice;
import kr.aicoschool.bid.notice.Source;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

/**
 * 공고 상세에 붙는 "이어진 것들": 첨부파일, 낙찰 결과, 사전규격 ↔ 본공고, 다른 출처의 같은 공고.
 */
@Service
public class NoticeLinks {

    /** 다른 공고 한 줄(상세에서 눌러 열기용) */
    public record Ref(long id, String source, String sourceLabel, String title, String organization, Instant deadlineAt) {
    }

    private final NamedParameterJdbcTemplate jdbc;
    private final AwardStore awards;

    public NoticeLinks(NamedParameterJdbcTemplate jdbc, AwardStore awards) {
        this.jdbc = jdbc;
        this.awards = awards;
    }

    public List<Attachments.Attachment> attachments(Notice n, String raw) {
        return Attachments.of(n.getSource(), raw);
    }

    /** 나라장터 공고면 같은 공고번호의 낙찰 결과 */
    public List<AwardStore.View> awards(Notice n) {
        return n.getSource() == Source.G2B ? awards.forNotice(n.getSourceKey()) : List.of();
    }

    /** 사전규격이면 이어진 본공고들 */
    public List<Ref> bidNotices(long id) {
        return refs("select bid_id from prespec_link where prespec_id = :id", id);
    }

    /** 본공고면 이어진 사전규격 */
    public List<Ref> prespecNotices(long id) {
        return refs("select prespec_id from prespec_link where bid_id = :id", id);
    }

    /** 같은 묶음의 다른 공고 */
    public List<Ref> duplicates(long id) {
        return refs("select d2.notice_id from notice_dup d1 join notice_dup d2 on d2.group_id = d1.group_id and d2.notice_id <> d1.notice_id where d1.notice_id = :id", id);
    }

    private List<Ref> refs(String idsSql, long id) {
        return jdbc.query("select id, source, title, organization, deadline_at from notice where id in (" + idsSql + ") order by posted_at desc nulls last, id desc",
                new MapSqlParameterSource("id", id), (rs, i) -> {
                    Source s = Source.valueOf(rs.getString("source"));
                    Timestamp d = rs.getTimestamp("deadline_at");
                    return new Ref(rs.getLong("id"), s.name(), s.label(), rs.getString("title"), rs.getString("organization"),
                            d == null ? null : d.toInstant());
                });
    }
}
