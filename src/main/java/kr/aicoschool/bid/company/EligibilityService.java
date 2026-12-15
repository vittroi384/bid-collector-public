package kr.aicoschool.bid.company;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** 회사 정보를 바꾼 뒤 이미 모은 나라장터 공고의 자격 표시를 다시 매긴다(공고의 "바뀜" 시각은 건드리지 않음). */
@Service
public class EligibilityService {

    private final JdbcTemplate jdbc;
    private final CompanyProfileStore company;

    public EligibilityService(JdbcTemplate jdbc, CompanyProfileStore company) {
        this.jdbc = jdbc;
        this.company = company;
    }

    @Transactional
    public int recomputeAll() {
        CompanyProfile p = company.get();
        record Row(long id, String raw, List<String> tags) {
        }
        List<Row> rows = jdbc.query("select id, raw, tags from notice where raw like '%\"_licenseLimits\"%' or raw like '%\"_regions\"%'"
                        + " or tags && array['자격 맞음','자격 없음','면허 확인']::text[]",
                (rs, i) -> new Row(rs.getLong(1), rs.getString(2), CompanyProfileStore.strings(rs.getArray(3))));
        int changed = 0;
        for (Row r : rows) {
            String tag = Eligibility.judge(r.raw(), p).tag();
            List<String> tags = new ArrayList<>(r.tags());
            tags.removeAll(Eligibility.TAGS);
            if (tag != null) {
                tags.add(tag);
            }
            if (!Objects.equals(tags, r.tags())) {
                jdbc.update(con -> {
                    var ps = con.prepareStatement("update notice set tags = ? where id = ?");
                    ps.setArray(1, con.createArrayOf("text", tags.toArray()));
                    ps.setLong(2, r.id());
                    return ps;
                });
                changed++;
            }
        }
        return changed;
    }
}
