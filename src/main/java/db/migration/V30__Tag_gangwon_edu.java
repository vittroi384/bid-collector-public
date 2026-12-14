package db.migration;

import kr.aicoschool.bid.collect.g2b.GangwonEdu;
import kr.aicoschool.bid.notice.Tags;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * 이미 모은 나라장터·사전규격 공고에 "강원교육" 표시를 한 번 붙인다(12-14 강원교육 표시 추가).
 * 새로 받는 공고는 수집할 때 붙으므로 이건 지난 공고용이다. 규칙은 수집과 같은 GangwonEdu 를 쓴다(SQL 로 따로 적지 않음).
 * 나라장터는 구간(최근 며칠)만 다시 받아서, 이게 없으면 지난 공고에는 표시가 끝까지 안 붙는다.
 */
public class V30__Tag_gangwon_edu extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        List<Long> ids = new ArrayList<>();
        try (Statement st = context.getConnection().createStatement();
             ResultSet rs = st.executeQuery("""
                     select id, source,
                            bid_try_jsonb(raw) ->> 'ntceInsttNm', bid_try_jsonb(raw) ->> 'ntceInsttCd',
                            bid_try_jsonb(raw) ->> 'dminsttNm', bid_try_jsonb(raw) ->> 'dminsttCd',
                            bid_try_jsonb(raw) ->> 'orderInsttNm', bid_try_jsonb(raw) ->> 'rlDminsttNm'
                     from notice
                     where source in ('G2B', 'G2B_PRESPEC') and not (tags @> array['강원교육'])""")) {
            while (rs.next()) {
                boolean edu = "G2B".equals(rs.getString(2))
                        ? GangwonEdu.matches(rs.getString(3), rs.getString(4)) || GangwonEdu.matches(rs.getString(5), rs.getString(6))
                        : GangwonEdu.matches(rs.getString(7), null) || GangwonEdu.matches(rs.getString(8), null);
                if (edu) {
                    ids.add(rs.getLong(1));
                }
            }
        }
        try (PreparedStatement up = context.getConnection().prepareStatement(
                "update notice set tags = array_append(tags, ?) where id = ?")) {
            for (long id : ids) {
                up.setString(1, Tags.GANGWON_EDU);
                up.setLong(2, id);
                up.addBatch();
            }
            up.executeBatch();
        }
    }
}
