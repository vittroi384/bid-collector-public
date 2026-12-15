package kr.aicoschool.bid.company;

import kr.aicoschool.bid.user.UserService;
import kr.aicoschool.bid.web.ApiError;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.Clock;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Pattern;

/** 회사 정보: 보기는 누구나, 고치기는 관리자. 고치면 이미 모은 공고의 자격 표시를 다시 매긴다. */
@RestController
@RequestMapping("/api/company")
public class CompanyController {

    public record Update(List<String> licenses, List<String> regions, List<String> checklistTemplate,
                         List<String> reportRecipients, Boolean dailyReport, Boolean monthlyReport) {
    }

    public record Saved(CompanyProfile profile, int rejudged) {
    }

    public record LicenseOption(String name, long count) {
    }

    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private final CompanyProfileStore store;
    private final EligibilityService eligibility;
    private final UserService users;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public CompanyController(CompanyProfileStore store, EligibilityService eligibility, UserService users,
                             JdbcTemplate jdbc, Clock clock) {
        this.store = store;
        this.eligibility = eligibility;
        this.users = users;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @GetMapping
    public CompanyProfile get() {
        return store.get();
    }

    @PutMapping
    @PreAuthorize("hasRole('ADMIN')")
    public Saved update(@RequestBody Update body, Authentication auth) {
        CompanyProfile now = store.get();
        List<String> recipients = body.reportRecipients() == null ? now.reportRecipients() : clean(body.reportRecipients(), 10, 120);
        for (String r : recipients) {
            if (!EMAIL.matcher(r).matches()) {
                throw new ApiError(HttpStatus.BAD_REQUEST, "메일 주소를 다시 확인해 주세요: " + r);
            }
        }
        CompanyProfile next = new CompanyProfile(
                body.licenses() == null ? now.licenses() : clean(body.licenses(), 100, 120),
                body.regions() == null ? now.regions() : clean(body.regions(), 20, 40),
                body.checklistTemplate() == null ? now.checklistTemplate() : clean(body.checklistTemplate(), 40, 200),
                recipients,
                body.dailyReport() == null ? now.dailyReport() : body.dailyReport(),
                body.monthlyReport() == null ? now.monthlyReport() : body.monthlyReport(),
                null, null);
        store.save(next, users.current(auth).getId(), clock.instant());
        int changed = eligibility.recomputeAll();
        return new Saved(store.get(), changed);
    }

    /** 최근 180일 공고의 면허 제한에 나온 면허(많이 나온 순). 회사 면허를 고를 때 쓴다. */
    @GetMapping("/license-options")
    public List<LicenseOption> licenseOptions() {
        return jdbc.query("""
                select l ->> 'name' as name, count(*) as cnt
                from notice n, jsonb_array_elements(n.raw::jsonb -> '_licenseLimits') l
                where n.source = 'G2B' and n.raw like '%"_licenseLimits"%' and n.first_seen_at > now() - interval '180 days'
                group by 1 order by 2 desc, 1 limit 300""",
                (rs, i) -> new LicenseOption(rs.getString(1), rs.getLong(2)));
    }

    static List<String> clean(List<String> in, int maxItems, int maxLen) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (String s : in) {
            String t = s == null ? "" : s.strip();
            if (t.isEmpty()) {
                continue;
            }
            if (t.length() > maxLen) {
                throw new ApiError(HttpStatus.BAD_REQUEST, maxLen + "자보다 긴 항목이 있어요: " + t.substring(0, 20) + "…");
            }
            out.add(t);
        }
        if (out.size() > maxItems) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "항목은 " + maxItems + "개까지 적을 수 있어요");
        }
        return List.copyOf(out);
    }
}
