package kr.aicoschool.bid.web;

import kr.aicoschool.bid.award.AwardStore;
import kr.aicoschool.bid.deal.DealService;
import kr.aicoschool.bid.link.Attachments;
import kr.aicoschool.bid.link.NoticeLinks;
import kr.aicoschool.bid.notice.Notice;
import kr.aicoschool.bid.notice.NoticeRepository;
import kr.aicoschool.bid.notice.Source;
import kr.aicoschool.bid.notice.Tags;
import kr.aicoschool.bid.rule.KeywordRule;
import kr.aicoschool.bid.rule.KeywordRuleRepository;
import kr.aicoschool.bid.user.UserService;
import org.springframework.format.annotation.DateTimeFormat;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

@RestController
@RequestMapping("/api/notices")
public class NoticeController {

    public record Option(String value, String label) {
    }

    public record Facets(List<String> categories, List<String> tags, List<Option> sources) {
    }

    public record Detail(long id, Source source, String sourceLabel, String sourceKey, String title, String organization,
                         String demandOrg, String kind, String region, Instant postedAt, Instant deadlineAt,
                         String detailUrl, Long amount, List<String> categories, List<String> tags, boolean excluded,
                         String excludedBy, Instant firstSeenAt, Instant updatedAt, String raw, String contractMethod,
                         int score, List<String> scoreReasons, DealService.DealView deal,
                         List<Attachments.Attachment> attachments, List<AwardStore.View> awards,
                         List<NoticeLinks.Ref> bidNotices, List<NoticeLinks.Ref> prespecNotices, List<NoticeLinks.Ref> duplicates,
                         kr.aicoschool.bid.company.Eligibility.Result eligibility, kr.aicoschool.bid.award.PriceGuide.Guide priceGuide,
                         Hidden hidden) {
    }

    /** 사람이 "관련 없음"으로 숨긴 공고면 누가·언제 */
    public record Hidden(String byName, Instant at) {
    }

    private final NoticeQuery query;
    private final NoticeRepository notices;
    private final KeywordRuleRepository rules;
    private final DealService deals;
    private final UserService users;
    private final Clock clock;
    private final JdbcTemplate jdbc;
    private final NoticeLinks links;
    private final kr.aicoschool.bid.company.CompanyProfileStore company;
    private final kr.aicoschool.bid.award.PriceGuide priceGuide;

    public NoticeController(NoticeQuery query, NoticeRepository notices, KeywordRuleRepository rules,
                            DealService deals, UserService users, Clock clock, JdbcTemplate jdbc, NoticeLinks links,
                            kr.aicoschool.bid.company.CompanyProfileStore company, kr.aicoschool.bid.award.PriceGuide priceGuide) {
        this.company = company;
        this.priceGuide = priceGuide;
        this.jdbc = jdbc;
        this.links = links;
        this.query = query;
        this.notices = notices;
        this.rules = rules;
        this.deals = deals;
        this.users = users;
        this.clock = clock;
    }

    @GetMapping
    public NoticeQuery.Page list(@RequestParam(required = false) String q,
                                 @RequestParam(defaultValue = "") List<String> category,
                                 @RequestParam(defaultValue = "") List<String> tag,
                                 @RequestParam(defaultValue = "") List<Source> source,
                                 @RequestParam(defaultValue = "false") boolean includeExcluded,
                                 @RequestParam(defaultValue = "false") boolean includeCanceled,
                                 @RequestParam(defaultValue = "false") boolean openOnly,
                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate deadlineFrom,
                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate deadlineTo,
                                 @RequestParam(defaultValue = "false") boolean mine,
                                 @RequestParam(defaultValue = "false") boolean hasDeal,
                                 @RequestParam(defaultValue = "false") boolean hideLinkedPrespec,
                                 @RequestParam(defaultValue = "false") boolean collapseDuplicates,
                                 @RequestParam(defaultValue = "true") boolean relevantOnly,
                                 @RequestParam(defaultValue = "false") boolean aiPick,
                                 @RequestParam(defaultValue = "DEADLINE") NoticeQuery.Sort sort,
                                 @RequestParam(defaultValue = "0") int page,
                                 @RequestParam(defaultValue = "30") int size,
                                 Authentication auth) {
        if (page < 0 || size < 1 || size > 100) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "쪽 번호나 크기를 다시 확인해 주세요");
        }
        Long me = mine ? users.current(auth).getId() : null;
        var f = new NoticeQuery.Filter(q, clean(category), clean(tag), source, includeExcluded, includeCanceled, openOnly,
                deadlineFrom, deadlineTo, mine, hasDeal, sort, page, size, hideLinkedPrespec, collapseDuplicates, relevantOnly, aiPick);
        return query.search(f, me);
    }

    @GetMapping("/facets")
    public Facets facets() {
        List<String> cats = rules.findAllByOrderByIdAsc().stream()
                .filter(r -> r.getKind() == KeywordRule.Kind.CATEGORY)
                .map(KeywordRule::getCategory).distinct().toList();
        List<Option> sources = Arrays.stream(Source.values())
                .filter(s -> s != Source.G2B_AWARD)   // 낙찰 결과는 공고가 아니라 출처 고르기에서 뺌
                .map(s -> new Option(s.name(), s.label())).toList();
        return new Facets(cats, tagWords(), sources);
    }

    @GetMapping("/{id}")
    public Detail detail(@PathVariable long id) {
        Notice n = notices.findById(id).orElseThrow(() -> new ApiError(HttpStatus.NOT_FOUND, "없는 공고예요"));
        var score = RecommendationScore.of(n.getTags(), n.getCategories(), n.getDeadlineAt(), clock.instant());
        String raw = jdbc.queryForObject("select raw from notice where id = ?", String.class, id);
        return new Detail(n.getId(), n.getSource(), n.getSource().label(), n.getSourceKey(), n.getTitle(), n.getOrganization(),
                n.getDemandOrg(), n.getKind(), n.getRegion(), n.getPostedAt(), n.getDeadlineAt(), n.getDetailUrl(), n.getAmount(),
                n.getCategories(), n.getTags(), n.isExcluded(), n.getExcludedBy(), n.getFirstSeenAt(), n.getUpdatedAt(), raw,
                contractMethod(raw, n.getTags()), score.points(), score.reasons(), deals.findByNotice(id),
                links.attachments(n, raw), links.awards(n), links.bidNotices(id), links.prespecNotices(id), links.duplicates(id),
                kr.aicoschool.bid.company.Eligibility.judge(raw, company.get()), priceGuide.of(n, raw),
                n.getHiddenAt() == null ? null : new Hidden(n.getHiddenBy() == null ? null
                        : jdbc.query("select display_name from app_user where id = ?", (rs, i) -> rs.getString(1), n.getHiddenBy())
                        .stream().findFirst().orElse(null), n.getHiddenAt()));
    }

    private static final ObjectMapper JSON = new ObjectMapper();

    /**
     * 계약 방식: 나라장터 원본의 계약체결방법명·낙찰방법명(cntrctCnclsMthdNm, sucsfbidMthdNm)을 그대로 보여 준다.
     * 원본에 없으면(다른 출처·JSON 아님) 표시로 짐작하고, 그것도 없으면 null.
     */
    static String contractMethod(String raw, List<String> tags) {
        try {
            JsonNode node = JSON.readTree(raw == null ? "" : raw);
            List<String> parts = new java.util.ArrayList<>();
            for (String key : List.of("cntrctCnclsMthdNm", "sucsfbidMthdNm")) {
                JsonNode v = node == null ? null : node.get(key);
                if (v != null && v.isString() && !v.asString().isBlank()) {
                    parts.add(v.asString().strip());
                }
            }
            if (!parts.isEmpty()) {
                return String.join(" · ", parts);
            }
        } catch (RuntimeException e) {
            // 원본이 JSON 이 아니면 표시로 짐작
        }
        if (tags.contains(Tags.SMALL_CONTRACT)) {
            return "소액 수의";
        }
        if (tags.contains(Tags.HARD)) {
            return "사전심사·협상 등";
        }
        return null;
    }

    /** Tags 에 정해 둔 말 전부(출처에서 표시를 더하면 자동으로 따라옴). */
    static List<String> tagWords() {
        return Arrays.stream(Tags.class.getDeclaredFields())
                .filter(fl -> Modifier.isStatic(fl.getModifiers()) && fl.getType() == String.class)
                .map(NoticeController::read).toList();
    }

    private static String read(Field f) {
        try {
            return (String) f.get(null);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    private static List<String> clean(List<String> in) {
        return in.stream().map(String::strip).filter(s -> !s.isEmpty()).distinct().toList();
    }
}
