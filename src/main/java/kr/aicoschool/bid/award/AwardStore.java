package kr.aicoschool.bid.award;

import kr.aicoschool.bid.collect.IngestService;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * award 표 읽기·쓰기. 같은 키(공고번호·차수·분류·재입찰)는 고쳐 쓰므로 몇 번 다시 받아도 결과가 같다.
 * 공고기관 이름은 낙찰 목록에 없어서, 같은 공고번호의 나라장터 공고(notice)가 있으면 그 기관을 쓴다.
 */
@Repository
public class AwardStore {

    /** 화면·다른 기능에 주는 모양. organization = 공고기관(없으면 수요기관) */
    public record View(String bidNtceNo, String bidNtceOrd, String bidClsfcNo, String title, String organization,
                       String demandOrg, String winner, String winnerBizno, Long amount, BigDecimal rate,
                       Integer bidders, Instant openedAt, LocalDate finalDate, Long noticeId) {
    }

    public record Winner(String winner, String winnerBizno, long count, long amount) {
    }

    public record Stats(long count, BigDecimal avgRate, List<Winner> topWinners) {
    }

    private static final String VIEW = """
            select a.bid_ntce_no, a.bid_ntce_ord, a.bid_clsfc_no, a.title, coalesce(n.organization, a.demand_org) as organization,
                   a.demand_org, a.winner, a.winner_bizno, a.amount, a.rate, a.bidders, a.opened_at, a.final_date, n.id as notice_id
            from award a
            left join notice n on n.source = 'G2B' and n.source_key = a.bid_ntce_no
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public AwardStore(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 넣거나 고친다. 받은 수·새로 넣은 수·바뀐 수. */
    @Transactional
    public IngestService.Counts upsert(List<Award> awards) {
        int inserted = 0;
        int updated = 0;
        for (Award a : awards) {
            // xmax = 0 이면 새로 들어간 줄, 아니면 기존 줄을 고친 것(PostgreSQL). 내용이 같으면 고치지 않는다
            List<Boolean> r = jdbc.query("""
                    insert into award (bid_ntce_no, bid_ntce_ord, bid_clsfc_no, rbid_no, division, title, demand_org, demand_org_code,
                                       winner, winner_bizno, amount, rate, bidders, opened_at, final_date, registered_at, raw)
                    values (:no, :ord, :clsfc, :rbid, :division, :title, :demandOrg, :demandOrgCode,
                            :winner, :bizno, :amount, :rate, :bidders, :openedAt, :finalDate, :registeredAt, :raw)
                    on conflict (bid_ntce_no, bid_ntce_ord, bid_clsfc_no, rbid_no) do update set
                        division = excluded.division, title = excluded.title, demand_org = excluded.demand_org,
                        demand_org_code = excluded.demand_org_code, winner = excluded.winner, winner_bizno = excluded.winner_bizno,
                        amount = excluded.amount, rate = excluded.rate, bidders = excluded.bidders, opened_at = excluded.opened_at,
                        final_date = excluded.final_date, registered_at = excluded.registered_at, raw = excluded.raw, updated_at = now()
                    where award.raw is distinct from excluded.raw
                    returning (xmax = 0) as inserted
                    """, params(a), (rs, i) -> rs.getBoolean(1));
            if (!r.isEmpty()) {
                if (r.getFirst()) inserted++;
                else updated++;
            }
        }
        return new IngestService.Counts(awards.size(), inserted, updated);
    }

    private static MapSqlParameterSource params(Award a) {
        return new MapSqlParameterSource()
                .addValue("no", a.bidNtceNo()).addValue("ord", a.bidNtceOrd()).addValue("clsfc", a.bidClsfcNo())
                .addValue("rbid", a.rbidNo()).addValue("division", a.division()).addValue("title", a.title())
                .addValue("demandOrg", a.demandOrg()).addValue("demandOrgCode", a.demandOrgCode())
                .addValue("winner", a.winner()).addValue("bizno", a.winnerBizno()).addValue("amount", a.amount())
                .addValue("rate", a.rate()).addValue("bidders", a.bidders()).addValue("openedAt", ts(a.openedAt()))
                .addValue("finalDate", a.finalDate() == null ? null : Date.valueOf(a.finalDate()))
                .addValue("registeredAt", ts(a.registeredAt())).addValue("raw", a.raw());
    }

    /** 기관(공고기관·수요기관 포함 검색), 낙찰업체, 공고명으로 거른다. 개찰 최신순. */
    public List<View> search(String org, String winner, String q, int page, int limit) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        String where = where(org, winner, q, p);
        p.addValue("limit", limit).addValue("offset", page * limit);
        return jdbc.query(VIEW + where + " order by a.opened_at desc nulls last, a.id desc limit :limit offset :offset", p, AwardStore::view);
    }

    public Stats stats(String org) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        String where = where(org, null, null, p);
        String from = " from award a left join notice n on n.source = 'G2B' and n.source_key = a.bid_ntce_no" + where;
        Map<String, Object> row = jdbc.queryForMap("select count(*) as cnt, round(avg(a.rate), 3) as avg_rate" + from, p);
        List<Winner> top = jdbc.query("select a.winner, max(a.winner_bizno) as bizno, count(*) as cnt, coalesce(sum(a.amount), 0) as amt" + from
                        + (where.isEmpty() ? " where" : " and") + " a.winner is not null"
                        + " group by a.winner order by cnt desc, amt desc, a.winner limit 10", p,
                (rs, i) -> new Winner(rs.getString("winner"), rs.getString("bizno"), rs.getLong("cnt"), rs.getLong("amt")));
        return new Stats(((Number) row.get("cnt")).longValue(), (BigDecimal) row.get("avg_rate"), top);
    }

    /** 공고 상세에 붙일 낙찰 결과(같은 공고번호 전부). */
    public List<View> forNotice(String bidNtceNo) {
        return jdbc.query(VIEW + " where a.bid_ntce_no = :no order by a.bid_ntce_ord desc, a.bid_clsfc_no, a.rbid_no desc",
                new MapSqlParameterSource("no", bidNtceNo), AwardStore::view);
    }

    private static String where(String org, String winner, String q, MapSqlParameterSource p) {
        List<String> w = new ArrayList<>();
        if (org != null && !org.isBlank()) {
            p.addValue("org", like(org));
            w.add("(a.demand_org ilike :org or n.organization ilike :org or n.demand_org ilike :org)");
        }
        if (winner != null && !winner.isBlank()) {
            p.addValue("winner", like(winner));
            w.add("a.winner ilike :winner");
        }
        if (q != null && !q.isBlank()) {
            p.addValue("q", like(q));
            w.add("(a.title ilike :q or a.bid_ntce_no ilike :q)");
        }
        return w.isEmpty() ? "" : " where " + String.join(" and ", w);
    }

    private static String like(String s) {
        return "%" + s.strip().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
    }

    private static View view(ResultSet rs, int i) throws SQLException {
        Timestamp opened = rs.getTimestamp("opened_at");
        Date fin = rs.getDate("final_date");
        return new View(rs.getString("bid_ntce_no"), rs.getString("bid_ntce_ord"), rs.getString("bid_clsfc_no"),
                rs.getString("title"), rs.getString("organization"), rs.getString("demand_org"), rs.getString("winner"),
                rs.getString("winner_bizno"), (Long) rs.getObject("amount"), rs.getBigDecimal("rate"),
                (Integer) rs.getObject("bidders"), opened == null ? null : opened.toInstant(),
                fin == null ? null : fin.toLocalDate(), (Long) rs.getObject("notice_id"));
    }

    private static Timestamp ts(Instant i) {
        return i == null ? null : Timestamp.from(i);
    }
}
