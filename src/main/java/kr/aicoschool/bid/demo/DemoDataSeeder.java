package kr.aicoschool.bid.demo;

import kr.aicoschool.bid.collect.IngestService;
import kr.aicoschool.bid.notice.NoticeDraft;
import kr.aicoschool.bid.notice.Source;
import kr.aicoschool.bid.notice.Tags;
import kr.aicoschool.bid.user.AppUser;
import kr.aicoschool.bid.user.AppUserRepository;
import kr.aicoschool.bid.user.UserService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * 개발용 예시 데이터. 프로필 "demo" 일 때만 켜진다(기본은 꺼짐). 모든 이름은 "예시"·"가상" 이 붙은 가짜다.
 * 계정: demo-admin / demo-kim / demo-lee (비밀번호 모두 demo-pass-1234). 이미 넣었으면 다시 넣지 않는다.
 */
@Component
@Profile("demo")
@Order(10)
public class DemoDataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);
    public static final String PASSWORD = "demo-pass-1234";

    private final UserService userService;
    private final AppUserRepository users;
    private final IngestService ingest;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public DemoDataSeeder(UserService userService, AppUserRepository users, IngestService ingest, JdbcTemplate jdbc, Clock clock) {
        this.userService = userService;
        this.users = users;
        this.ingest = ingest;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        Integer seeded = jdbc.queryForObject("select count(*) from notice where source_key like 'DEMO-%'", Integer.class);
        if (seeded != null && seeded > 0) {
            log.info("예시 데이터가 이미 있어요");
            return;
        }
        long admin = user("demo-admin", "예시 관리자", AppUser.Role.ADMIN, true);
        long kim = user("demo-kim", "예시 김영업", AppUser.Role.MEMBER, true);
        long lee = user("demo-lee", "예시 이담당", AppUser.Role.MEMBER, true);
        user("demo-off", "예시 퇴사자", AppUser.Role.MEMBER, false);

        Instant now = clock.instant();
        Random rnd = new Random(20261214);
        List<NoticeDraft> drafts = new ArrayList<>();
        String[] orgs = {"가상시청", "예시군 교육지원청", "가상도 정보문화진흥원(예시)", "예시대학교 산학협력단", "가상구 청소년수련관",
                "예시시 문화재단", "가상도청", "예시 공공기관"};
        String[][] titles = {
                {"[예시] 2027 가상시 초등 AI 코딩 캠프 운영 용역", Tags.GANGWON_ONLY, Tags.SMALL_CONTRACT},
                {"[예시] 예시군 늘봄학교 디지털 새싹 강사 파견", Tags.GANGWON_ONLY},
                {"[예시] 가상도 관광 홍보영상 제작", Tags.GANGWON, Tags.SMALL_CONTRACT},
                {"[예시] 예시시 축제 체험부스 운영 대행", Tags.GANGWON},
                {"[예시] 가상구 누리집 고도화 및 유지보수", Tags.NATIONWIDE, Tags.HARD},
                {"[예시] 청소년 메이커 교육 프로그램 운영", Tags.SMALL_CONTRACT},
                {"[예시] 공공데이터 챗봇 시스템 구축", Tags.NATIONWIDE, Tags.HARD, Tags.SW_BIZ},
                {"[예시] 지역 박람회 행사 운영 용역", Tags.GANGWON_ONLY},
                {"[예시] 인공지능 진로체험 교육 위탁", Tags.GICA, Tags.GANGWON_ONLY},
                {"[예시] 기관 유튜브 숏폼 콘텐츠 제작", Tags.NATIONWIDE},
                {"[예시] 스마트 교실 플랫폼 구축 사전규격 공개", Tags.PRESPEC, Tags.SW_BIZ},
                {"[예시] 드론교육 체험 캠프 운영", Tags.GANGWON, Tags.SMALL_CONTRACT},
                {"[예시] 디지털 역량 강화 교육 운영", Tags.NATIONWIDE},
                {"[예시] 페스티벌 스탬프 투어 앱 개발", Tags.GANGWON_ONLY, Tags.SMALL_CONTRACT},
                {"[예시] 미디어 교육 강사 인력 풀 구성", Tags.NATIONWIDE},
                {"[예시] 정보시스템 통합 유지보수(협상에 의한 계약)", Tags.HARD, Tags.SW_BIZ},
                {"[예시] 가상청사 청소 용역", Tags.GANGWON},
                {"[예시] 제설 장비 임차", Tags.GANGWON_ONLY},
                {"[예시] 예시군 하수관로 준설 공사", Tags.NATIONWIDE},
                {"[예시] 에듀테크 체험교육 프로그램 운영", Tags.GANGWON},
        };
        Source[] sources = {Source.G2B, Source.G2B, Source.BIZINFO, Source.G2B_PRESPEC, Source.KSTARTUP, Source.GWD, Source.KOCCA, Source.MSIT};
        for (int i = 0; i < 72; i++) {
            String[] t = titles[i % titles.length];
            String title = t[0] + (i >= titles.length ? " (" + (i / titles.length + 1) + "차)" : "");
            List<String> tags = new ArrayList<>(List.of(t).subList(1, t.length));
            Source source = tags.contains(Tags.PRESPEC) ? Source.G2B_PRESPEC : sources[i % sources.length];
            long days = (i * 7L) % 50 - 12;  // -12 ~ 37일
            Instant deadline = i % 11 == 5 ? null : now.plus(Duration.ofDays(days)).plus(Duration.ofHours(rnd.nextInt(10)));
            Instant posted = now.minus(Duration.ofDays(rnd.nextInt(60) + 1));
            Long amount = i % 4 == 0 ? null : (long) (rnd.nextInt(40) + 1) * 5_000_000L;
            String raw = "{\"demo\":true,\"note\":\"예시 데이터, 실제 공고 아님\",\"no\":" + i + "}";
            drafts.add(new NoticeDraft(source, "DEMO-" + i, title, orgs[i % orgs.length], null,
                    i % 3 == 0 ? "물품" : "용역", "강원", posted, deadline, "https://example.com/demo/" + i, amount, raw, tags));
        }
        ingest.ingest(drafts);
        // 통계의 달별 그래프가 보이게 처음 모은 때를 지난 몇 달로 퍼뜨린다
        jdbc.update("update notice set first_seen_at = posted_at where source_key like 'DEMO-%' and posted_at is not null");
        // 정정·취소 표시 보기용(취소는 목록 기본에서 숨겨짐)
        jdbc.update("update notice set tags = array_append(tags, ?) where source_key in ('DEMO-1', 'DEMO-21')", Tags.AMENDED);
        jdbc.update("update notice set tags = array_append(tags, ?) where source_key = 'DEMO-2'", Tags.CANCELED);

        List<Long> ids = jdbc.queryForList("select id from notice where source_key like 'DEMO-%' and excluded = false order by id", Long.class);
        long[] people = {admin, kim, lee};
        String[][] flows = {
                {"INTEREST"}, {"INTEREST"}, {"INTEREST"}, {"INTEREST"}, {"INTEREST", "REVIEW"}, {"INTEREST", "REVIEW"},
                {"INTEREST", "REVIEW"}, {"INTEREST", "REVIEW", "SUBMITTED"}, {"INTEREST", "REVIEW", "SUBMITTED"},
                {"INTEREST", "REVIEW", "SUBMITTED", "WON"}, {"INTEREST", "REVIEW", "SUBMITTED", "WON"},
                {"INTEREST", "REVIEW", "SUBMITTED", "WON"}, {"INTEREST", "REVIEW", "SUBMITTED", "LOST"},
                {"INTEREST", "REVIEW", "SUBMITTED", "LOST"}, {"INTEREST", "DROPPED"}, {"INTEREST", "REVIEW", "DROPPED"},
                {"INTEREST", "REVIEW", "SUBMITTED"}, {"INTEREST", "REVIEW", "SUBMITTED", "WON"}, {"INTEREST"}, {"INTEREST", "REVIEW"},
        };
        for (int i = 0; i < flows.length && i < ids.size(); i++) {
            String[] flow = flows[i];
            long who = people[i % people.length];
            Instant t = now.minus(Duration.ofDays(20L * flow.length + i * 3L));
            Long dealId = jdbc.queryForObject("""
                    insert into deal (notice_id, status, assignee_id, bid_amount, created_by, created_at, updated_at)
                    values (?, ?, ?, ?, ?, ?, ?) returning id""", Long.class,
                    ids.get(i * 3 % ids.size()), flow[flow.length - 1], who, flow.length >= 3 ? (long) (rnd.nextInt(30) + 3) * 1_000_000L : null,
                    who, Timestamp.from(t), Timestamp.from(t));
            String prev = null;
            for (String s : flow) {
                jdbc.update("insert into deal_status_history (deal_id, from_status, to_status, changed_by, changed_at) values (?, ?, ?, ?, ?)",
                        dealId, prev, s, who, Timestamp.from(t));
                prev = s;
                t = t.plus(Duration.ofDays(rnd.nextInt(12) + 2).plusHours(rnd.nextInt(20)));
            }
            jdbc.update("update deal set updated_at = ? where id = ?", Timestamp.from(t.isAfter(now) ? now : t), dealId);
            if (i % 2 == 0) {
                jdbc.update("insert into deal_note (deal_id, author_id, body, created_at) values (?, ?, ?, ?)", dealId, who,
                        "[예시] 과업지시서 확인했어요. 강사 3명 일정 맞춰 볼게요.", Timestamp.from(now.minus(Duration.ofDays(3))));
            }
        }

        // 수집 현황 화면용 가짜 기록
        Object[][] runs = {
                {"G2B", "SUCCESS", 124, 18, 3, null}, {"BIZINFO", "SUCCESS", 56, 7, 0, null},
                {"KSTARTUP", "FAILED", 0, 0, 0, "[예시] 응답 시간 초과 (30초)"}, {"GOV24", "SKIPPED", 0, 0, 0, "인증키 없음"},
                {"G2B_PRESPEC", "SUCCESS", 31, 4, 1, null},
        };
        for (Object[] r : runs) {
            Instant started = now.minus(Duration.ofHours(2));
            jdbc.update("""
                    insert into collection_run (source, status, window_from, window_to, fetched, inserted, updated, message, started_at, finished_at)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""", r[0], r[1], Timestamp.from(started.minus(Duration.ofHours(7))),
                    Timestamp.from(started), r[2], r[3], r[4], r[5], Timestamp.from(started), Timestamp.from(started.plusSeconds(40)));
        }
        log.info("예시 데이터를 넣었어요: 공고 {}건, 계정 demo-admin·demo-kim·demo-lee (비밀번호 {})", drafts.size(), PASSWORD);
    }

    private long user(String username, String name, AppUser.Role role, boolean active) {
        AppUser u = users.findByUsername(username).orElseGet(() -> userService.create(username, PASSWORD, name, role));
        if (!active) {
            u.setActive(false);
            users.save(u);
        }
        return u.getId();
    }
}
