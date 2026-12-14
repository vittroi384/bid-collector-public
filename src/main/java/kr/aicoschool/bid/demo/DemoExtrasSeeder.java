package kr.aicoschool.bid.demo;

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

/**
 * 고도화 2차 화면(일정·저장 검색·활동 기록)용 예시 데이터. DemoDataSeeder 다음에 돈다. 프로필 "demo" 만.
 * - 진행 중 딜의 공고 절반을 나라장터 모양 원본으로 바꿔 현장설명회·참가자격 등록 마감이 달력에 보이게
 * - 진행 중 딜에 우리 마감(공고 마감 이틀 전)
 * - 예시 계정에 저장 검색 2개(20일 전에 연 것으로 → "새 공고 N" 이 보임), 활동 기록 몇 줄
 * 이미 넣었으면 다시 넣지 않는다.
 */
@Component
@Profile("demo")
@Order(20)
public class DemoExtrasSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoExtrasSeeder.class);

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public DemoExtrasSeeder(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        Integer done = jdbc.queryForObject("select count(*) from saved_search s join app_user u on u.id = s.user_id where u.username = 'demo-kim'", Integer.class);
        Integer demo = jdbc.queryForObject("select count(*) from notice where source_key like 'DEMO-%'", Integer.class);
        if (done == null || done > 0 || demo == null || demo == 0) {
            return;
        }
        Instant now = clock.instant();
        // 진행 중 딜 공고 중 마감이 앞으로인 것: 짝수 번째는 나라장터 원본 모양(현장설명회 = 마감 5일 전 14시, 참가자격 등록 = 마감 하루 전 18시)
        jdbc.update("""
                update notice n set source = 'G2B', raw = json_build_object(
                    'demo', true, 'note', '예시 데이터, 실제 공고 아님',
                    'dcmtgOprtnDt', to_char(((n.deadline_at at time zone 'Asia/Seoul')::date - 5) + time '14:00', 'YYYY-MM-DD HH24:MI:SS'),
                    'dcmtgOprtnPlce', '가상시청 3층 회의실(예시)',
                    'bidQlfctRgstDt', to_char(((n.deadline_at at time zone 'Asia/Seoul')::date - 1) + time '18:00', 'YYYY-MM-DD HH24:MI'))::text
                from deal d
                where d.notice_id = n.id and d.status in ('INTEREST', 'REVIEW', 'SUBMITTED') and n.deadline_at > ? and d.id % 2 = 0
                """, Timestamp.from(now));
        jdbc.update("""
                update deal d set due_date = (n.deadline_at at time zone 'Asia/Seoul')::date - 2
                from notice n where n.id = d.notice_id and d.status in ('INTEREST', 'REVIEW', 'SUBMITTED') and n.deadline_at > ?
                """, Timestamp.from(now));

        Timestamp opened = Timestamp.from(now.minus(Duration.ofDays(20)));
        Timestamp created = Timestamp.from(now.minus(Duration.ofDays(30)));
        for (String user : new String[]{"demo-kim", "demo-admin"}) {
            jdbc.update("insert into saved_search (user_id, name, filters, last_opened_at, created_at) select id, ?, ?, ?, ? from app_user where username = ?",
                    "강원 소액 용역", "{\"tag\":[\"강원제한\"],\"sort\":\"DEADLINE\",\"hideLinkedPrespec\":true,\"collapseDuplicates\":true}", opened, created, user);
            jdbc.update("insert into saved_search (user_id, name, filters, last_opened_at, created_at) select id, ?, ?, ?, ? from app_user where username = ?",
                    "AI 교육", "{\"q\":\"교육\",\"hideLinkedPrespec\":true,\"collapseDuplicates\":true}", opened, created, user);
        }

        Object[][] logs = {
                {"demo-admin", "LOGIN", null, null, 50},
                {"demo-kim", "LOGIN", null, null, 40},
                {"demo-kim", "DEAL_STATUS", "[예시] 2027 가상시 초등 AI 코딩 캠프 운영 용역", "관심 → 검토중", 38},
                {"demo-kim", "NOTE_ADD", "[예시] 2027 가상시 초등 AI 코딩 캠프 운영 용역", "[예시] 과업지시서 확인했어요. 강사 3명 일정 맞춰 볼게요.", 37},
                {"demo-lee", "LOGIN_FAILED", null, "아이디나 비밀번호가 틀림", 30},
                {"demo-admin", "KEYWORD_ADD", "공시송달", "제외 키워드", 20},
                {"demo-admin", "COLLECT_RUN", null, null, 10},
                {"demo-admin", "EXPORT", "공고 목록", "42건 / 조건에 맞는 42건", 5},
        };
        for (Object[] l : logs) {
            jdbc.update("insert into audit_log (at, user_id, username, action, target, detail) select ?, id, username, ?, ?, ? from app_user where username = ?",
                    Timestamp.from(now.minus(Duration.ofMinutes(((Integer) l[4]) * 37L))), l[1], l[2], l[3], l[0]);
        }
        log.info("예시 데이터(일정·저장 검색·활동 기록)를 넣었어요");
    }
}
