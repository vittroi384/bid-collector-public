package kr.aicoschool.bid.collect.gwedu;

import kr.aicoschool.bid.collect.ApiException;
import kr.aicoschool.bid.collect.CollectWindow;
import kr.aicoschool.bid.collect.SourceCollector;
import kr.aicoschool.bid.collect.detail.DeadlineText;
import kr.aicoschool.bid.config.BidProperties;
import kr.aicoschool.bid.notice.NoticeDraft;
import kr.aicoschool.bid.notice.Source;
import kr.aicoschool.bid.notice.Tags;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.net.URI;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import java.util.regex.Pattern;

/**
 * 강원 교육청 게시판 (docs/edu-boards.md): 교육지원청 17곳 입찰 게시판 + 도교육청 계약공개 공고보기. API 없음.
 *
 * 수집 예절 (robots.txt 2026-12-14: 지원청은 /front·/apple/, 도교육청은 /nurizip/search/ 만 막음 → 아래 경로는 허용)
 * - User-Agent aicoschool-bid-collector/1.0, 같은 호스트에는 1.2초 넘게 쉬고 부른다(HostPacer).
 * - 목록: 지원청마다 RSS 1번 + 목록 첫 쪽 1번(호스트당 2번), 도교육청은 목록 첫 쪽 1번. 실패해도 다시 부르지 않고 다음 수집(6시간 뒤)에 맡긴다.
 * - 오래 새 글이 없는 지원청(기본 홍천·정선·양구)은 설정 bid.gwedu.skip 으로 건너뛴다.
 * - 한 게시판이 실패해도 나머지는 받는다. 전부 실패하면 출처 실패로 남긴다.
 *
 * RSS 로 제목·링크(최근 20건)를, 목록 첫 쪽(10건)으로 작성일을 얻는다. 같은 글번호는 한 건(제목은 RSS, 날짜는 목록).
 * RSS 에만 있는 글(11~20번째)은 목록에 날짜가 없어 상세 쪽을 읽을 때 작성일을 채운다.
 * 작성일이 MAX_AGE(30일)보다 오래된 글은 받지 않는다(입찰 기간이 보통 1~2주라 이미 끝났고, 마감 없이 열린 공고처럼 보이면 목록만 어지럽다).
 * RSS 에만 있는 글은 목록의 가장 오래된 글보다 더 오래되었으므로, 그 날짜가 MAX_AGE 밖이면 같이 뺀다.
 * (12-14 첫 실제 수집에서 조용한 게시판의 첫 쪽이 몇 달 전 글이라 날짜 없는 글이 140건 생겨서 정함)
 *
 * 상세 쪽 (collect/detail/DetailDeadlines 와 같은 방식):
 * - 아직 상세를 읽은 적 없는 글만, 한 번에 MAX_READS 건까지, 새 글부터(못 읽은 글은 다음 수집에 이어서 읽는다).
 * - 읽은 결과(마감·나라장터 공고번호·작성일)는 원본(raw JSON)에 남기고, 다음 수집부터는 저장된 값을 이어 쓴다(Notice.apply 가 덮어쓰므로).
 * - 마감은 DeadlineText(제출기간·접수기간 줄의 끝 날짜). 나라장터 공고번호(R26BK…)는 본문에서 처음 나온 것.
 * - 상세 하나가 실패하면 그 글만 다음 수집에 다시 읽는다.
 *
 * 나라장터 공고번호가 있으면 link.DuplicateGroups 가 같은 번호의 나라장터 공고와 한 묶음으로 잇고 나라장터 줄을 대표로 둔다
 * → 목록에는 한 줄, 상세에는 "교육청 게시판에도 올라왔어요".
 *
 * 표시: 모두 강원교육. 제목에 "소액 수의"·"수의 견적"이 있으면 소액수의도(게시판에는 계약 방식 칸이 없어 제목으로만 본다).
 */
@Component
public class GweduCollector implements SourceCollector {

    private static final Logger log = LoggerFactory.getLogger(GweduCollector.class);

    static final String USER_AGENT = "aicoschool-bid-collector/1.0";
    static final int MAX_READS = 30;
    static final int MAX_AGE_DAYS = 30;
    private static final Pattern SMALL = Pattern.compile("소액\\s*수의|수의\\s*견적");
    static final String GWE_KEY_PREFIX = "gwe-";

    private final RestClient http;
    private final BidProperties props;
    private final GweduProperties gwedu;
    private final NamedParameterJdbcTemplate jdbc;
    private final Clock clock;
    private final JsonMapper json = JsonMapper.builder().build();
    final HostPacer pacer;

    @Autowired
    public GweduCollector(RestClient publicApiClient, BidProperties props, GweduProperties gwedu,
                          NamedParameterJdbcTemplate jdbc, Clock clock) {
        this(publicApiClient, props, gwedu, jdbc, clock, new HostPacer(Duration.ofMillis(1200)));
    }

    GweduCollector(RestClient http, BidProperties props, GweduProperties gwedu, NamedParameterJdbcTemplate jdbc, Clock clock,
                   HostPacer pacer) {
        this.http = http;
        this.props = props;
        this.gwedu = gwedu;
        this.jdbc = jdbc;
        this.clock = clock;
        this.pacer = pacer;
    }

    @Override
    public Source source() {
        return Source.GWEDU;
    }

    @Override
    public boolean enabled() {
        return true;
    }

    @Override
    public boolean usesWindow() {
        return false;
    }

    /** 이번에 돌 교육지원청 게시판(설정의 skip 을 뺀 것) */
    List<GweduBoards.Board> boards() {
        return GweduBoards.ALL.stream().filter(b -> !gwedu.skip().contains(b.name())).toList();
    }

    @Override
    public List<NoticeDraft> fetch(CollectWindow ignored) {
        List<NoticeDraft> drafts = new ArrayList<>();
        int tried = 0;
        int failed = 0;
        for (GweduBoards.Board b : boards()) {
            tried++;
            List<GweduPages.Post> rss = null;
            List<GweduPages.Post> list = null;
            try {
                rss = GweduPages.rss(get(b.host(), b.rssUrl()));
            } catch (RuntimeException e) {
                log.warn("강원 교육청 {} RSS 실패: {}", b.name(), e.toString());
            }
            try {
                list = GweduPages.boardList(get(b.host(), b.listUrl()), b.listUrl());
            } catch (RuntimeException e) {
                log.warn("강원 교육청 {} 목록 실패: {}", b.name(), e.toString());
            }
            if (rss == null && list == null) {
                failed++;
                continue;
            }
            for (GweduPages.Post p : recentOnly(merge(rss, list), list, cutoff())) {
                drafts.add(boardDraft(b, p));
            }
        }
        tried++;
        try {
            List<GweduPages.Post> gwe = GweduPages.gweList(get(GweduBoards.GWE_HOST, GweduBoards.GWE_LIST), GweduBoards.GWE_LIST);
            for (GweduPages.Post p : recentOnly(gwe, gwe, cutoff())) {
                drafts.add(gweDraft(p));
            }
        } catch (RuntimeException e) {
            log.warn("강원 교육청 도교육청 계약공개 목록 실패: {}", e.toString());
            failed++;
        }
        if (failed == tried) {
            throw new ApiException("강원 교육청 게시판 " + tried + "곳을 모두 못 읽음", true);
        }
        if (failed > 0) {
            log.warn("강원 교육청 게시판 {}곳 중 {}곳 실패(나머지는 저장)", tried, failed);
        }
        return fillDetails(drafts);
    }

    /** 같은 글번호는 한 건. 제목은 RSS(먼저), 작성일은 목록. 순서는 목록 → RSS 에만 있는 것 */
    static List<GweduPages.Post> merge(List<GweduPages.Post> rss, List<GweduPages.Post> list) {
        Map<String, GweduPages.Post> bySeq = new LinkedHashMap<>();
        Map<String, String> rssTitles = new HashMap<>();
        if (rss != null) {
            rss.forEach(p -> rssTitles.put(p.seq(), p.title()));
        }
        if (list != null) {
            for (GweduPages.Post p : list) {
                bySeq.put(p.seq(), new GweduPages.Post(p.seq(), rssTitles.getOrDefault(p.seq(), p.title()), p.posted()));
            }
        }
        if (rss != null) {
            rss.forEach(p -> bySeq.putIfAbsent(p.seq(), p));
        }
        return new ArrayList<>(bySeq.values());
    }

    /** 이 날보다 앞에 올라온 글은 받지 않는다 */
    LocalDate cutoff() {
        return LocalDate.now(clock.withZone(props.zone())).minusDays(MAX_AGE_DAYS);
    }

    /**
     * 작성일이 cutoff 보다 앞인 글을 뺀다. 작성일 모르는 글(RSS 에만 있는 글)은 목록의 가장 오래된 글보다 오래되었으므로
     * 그 날짜가 cutoff 보다 앞이면 같이 뺀다. 목록을 못 받았으면(list 가 null·빈 것) 남긴다(상세에서 날짜를 읽는다).
     */
    static List<GweduPages.Post> recentOnly(List<GweduPages.Post> posts, List<GweduPages.Post> list, LocalDate cutoff) {
        LocalDate oldest = list == null ? null : list.stream().map(GweduPages.Post::posted).filter(Objects::nonNull)
                .min(Comparator.naturalOrder()).orElse(null);
        boolean undatedOld = oldest != null && oldest.isBefore(cutoff);
        return posts.stream().filter(p -> p.posted() == null ? !undatedOld : !p.posted().isBefore(cutoff)).toList();
    }

    private NoticeDraft boardDraft(GweduBoards.Board b, GweduPages.Post p) {
        ObjectNode raw = json.createObjectNode().put("board", b.name() + "교육지원청").put("boardId", b.boardId()).put("seq", p.seq());
        return draft(b.s() + "-" + p.seq(), p.title(), b.organization(), "교육지원청 입찰 게시판", p.posted(), b.viewUrl(p.seq()), raw);
    }

    private static final Pattern BRACKET_ORG = Pattern.compile("^\\s*\\[([가-힣]{2,6})교육지원청]");

    /** 도교육청 게시판: 제목 앞 "[횡성교육지원청]" 이 있으면 그 지원청을 기관으로, 없으면 도교육청 */
    private NoticeDraft gweDraft(GweduPages.Post p) {
        var m = BRACKET_ORG.matcher(p.title());
        String org = m.find() ? "강원특별자치도" + m.group(1) + "교육지원청" : "강원특별자치도교육청";
        ObjectNode raw = json.createObjectNode().put("board", "도교육청 계약공개").put("seq", p.seq());
        return draft(GWE_KEY_PREFIX + p.seq(), p.title(), org, "도교육청 계약공개 공고", p.posted(), GweduBoards.gweViewUrl(p.seq()), raw);
    }

    private NoticeDraft draft(String key, String title, String org, String kind, LocalDate posted, String url, ObjectNode raw) {
        List<String> tags = new ArrayList<>(List.of(Tags.GANGWON_EDU));
        if (SMALL.matcher(title).find()) {
            tags.add(Tags.SMALL_CONTRACT);
        }
        raw.put("title", title);
        return new NoticeDraft(Source.GWEDU, key, title, org, null, kind, "강원",
                posted == null ? null : posted.atStartOfDay(props.zone()).toInstant(), null, url, null, raw.toString(), tags);
    }

    /** 이미 저장된 글: 상세에서 읽은 값(raw)과 마감·작성일 */
    record Stored(JsonNode raw, Instant deadline, Instant posted) {
        boolean detailRead() {
            return raw != null && raw.path("detailRead").asBoolean(false);
        }
    }

    Map<String, Stored> stored(Collection<String> keys) {
        Map<String, Stored> out = new HashMap<>();
        if (keys.isEmpty()) {
            return out;
        }
        jdbc.query("select source_key, raw, deadline_at, posted_at from notice where source = 'GWEDU' and source_key in (:keys)",
                new MapSqlParameterSource("keys", keys), rs -> {
                    JsonNode raw;
                    try {
                        raw = json.readTree(rs.getString("raw"));
                    } catch (RuntimeException e) {
                        raw = null;
                    }
                    Timestamp d = rs.getTimestamp("deadline_at");
                    Timestamp p = rs.getTimestamp("posted_at");
                    out.put(rs.getString("source_key"), new Stored(raw, d == null ? null : d.toInstant(), p == null ? null : p.toInstant()));
                });
        return out;
    }

    /** 상세 쪽으로 마감·나라장터 번호·작성일 채우기(위 설명). */
    List<NoticeDraft> fillDetails(List<NoticeDraft> drafts) {
        Map<String, Stored> stored = stored(drafts.stream().map(NoticeDraft::sourceKey).distinct().toList());
        // 새 글부터 읽는다(작성일 모르는 RSS 글은 뒤로)
        List<NoticeDraft> order = new ArrayList<>(drafts);
        order.sort(Comparator.comparing(NoticeDraft::postedAt, Comparator.nullsFirst(Comparator.<Instant>naturalOrder())).reversed());
        Set<String> toRead = new HashSet<>();
        for (NoticeDraft d : order) {
            Stored s = stored.get(d.sourceKey());
            boolean read = s != null && s.detailRead();
            if (!read && toRead.size() < MAX_READS) {
                toRead.add(d.sourceKey());
            }
        }
        List<NoticeDraft> out = new ArrayList<>(drafts.size());
        Set<String> done = new HashSet<>();
        for (NoticeDraft d : drafts) {
            if (!done.add(d.sourceKey())) {
                continue;   // 같은 글이 두 번 오면 한 번만
            }
            Stored s = stored.get(d.sourceKey());
            out.add(toRead.contains(d.sourceKey()) ? withDetail(d) : carry(d, s));
        }
        return out;
    }

    /** 상세를 읽지 않는 글: 저장된 마감·번호·작성일을 이어 쓴다 */
    private NoticeDraft carry(NoticeDraft d, Stored s) {
        if (s == null || s.raw() == null) {
            return d;
        }
        ObjectNode raw = (ObjectNode) json.readTree(d.raw());
        for (String f : List.of("g2bNo", "detailRead")) {
            if (s.raw().has(f)) {
                raw.set(f, s.raw().get(f));
            }
        }
        return with(d, d.postedAt() != null ? d.postedAt() : s.posted(), s.deadline(), raw);
    }

    private NoticeDraft withDetail(NoticeDraft d) {
        ObjectNode raw = (ObjectNode) json.readTree(d.raw());
        try {
            URI uri = URI.create(d.detailUrl());
            GweduPages.Detail detail = GweduPages.detail(get(uri.getHost(), d.detailUrl()), d.detailUrl());
            Instant posted = d.postedAt();
            if (posted == null && detail.posted() != null) {
                posted = detail.posted().atStartOfDay(props.zone()).toInstant();
            }
            LocalDate base = posted == null ? LocalDate.now(clock.withZone(props.zone())) : posted.atZone(props.zone()).toLocalDate();
            Instant deadline = DeadlineText.extract(detail.text(), base, props.zone());
            String no = GweduPages.g2bNo(detail.text());
            if (no != null) {
                raw.put("g2bNo", no);
            }
            raw.put("detailRead", true);
            return with(d, posted, deadline, raw);
        } catch (RuntimeException e) {
            log.warn("강원 교육청 상세 쪽 읽기 실패(다음 수집에 다시): {} {}", d.detailUrl(), e.toString());
            return d;
        }
    }

    private static NoticeDraft with(NoticeDraft d, Instant posted, Instant deadline, ObjectNode raw) {
        return new NoticeDraft(d.source(), d.sourceKey(), d.title(), d.organization(), d.demandOrg(), d.kind(), d.region(),
                posted, deadline, d.detailUrl(), d.amount(), raw.toString(), d.tags());
    }

    private byte[] get(String host, String url) {
        pacer.await(host);
        return http.get().uri(URI.create(url)).header("User-Agent", USER_AGENT).retrieve().body(byte[].class);
    }

    /** 같은 호스트에 잇달아 부를 때 gap 만큼 쉰다(수집 예절). 다른 호스트는 바로 */
    static final class HostPacer {
        private final Duration gap;
        private final Map<String, Long> last = new HashMap<>();

        HostPacer(Duration gap) {
            this.gap = gap;
        }

        synchronized void await(String host) {
            Long prev = last.get(host);
            if (prev != null) {
                long wait = prev + gap.toMillis() - System.currentTimeMillis();
                if (wait > 0) {
                    try {
                        Thread.sleep(wait);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException("강원 교육청 수집 중단", e);
                    }
                }
            }
            last.put(host, System.currentTimeMillis());
        }
    }
}
