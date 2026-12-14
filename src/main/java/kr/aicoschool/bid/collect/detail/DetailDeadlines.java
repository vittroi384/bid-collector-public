package kr.aicoschool.bid.collect.detail;

import kr.aicoschool.bid.config.BidProperties;
import kr.aicoschool.bid.notice.Notice;
import kr.aicoschool.bid.notice.NoticeDraft;
import kr.aicoschool.bid.notice.NoticeRepository;
import kr.aicoschool.bid.notice.Tags;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 목록에 마감일이 없는 출처(강원테크노파크·강원도청·과기정통부)의 마감일을 상세 쪽에서 채운다.
 * 수집기 fetch() 안에서 부른다 → IngestService·CollectionService 는 그대로.
 * - 이미 마감일이 저장된 공고는 상세 쪽을 다시 받지 않고 저장된 값을 그대로 넣는다
 *   (Notice.apply 가 받은 값으로 덮어쓰므로 null 을 넣으면 지워진다).
 * - 상세 쪽은 마감일이 아직 없고 게시일이 RECENT(3일) 안인 공고만, 한 번에 MAX_READS 건까지 받는다.
 *   수집은 1시간마다지만 같은 공고의 상세 쪽은 RETRY(6시간)에 한 번만 다시 읽는다 → 한 공고를 많아야 12번쯤 읽고,
 *   그래도 못 찾으면 더 읽지 않는다(못 읽은 날 다음 번에 다시 해 볼 여유는 남김).
 *   마지막으로 읽은 시각은 메모리에만 둔다: 앱을 다시 켜면 한 번 더 읽을 수 있을 뿐이라 저장하지 않는다.
 * - 상세 쪽 하나가 실패해도 그 공고만 마감일 없이 두고 넘어간다(출처 수집은 성공).
 * - 목록 제목이 ".." 로 잘렸으면 상세 쪽의 전체 제목(또는 저장된 전체 제목)을 쓴다.
 */
@Component
public class DetailDeadlines {

    private static final Logger log = LoggerFactory.getLogger(DetailDeadlines.class);

    static final int MAX_READS = 30;
    static final Duration RECENT = Duration.ofDays(3);
    static final Duration RETRY = Duration.ofHours(6);

    /** 마감일을 OCR 로 찾았다는 표시를 원본(raw) 끝에 남긴다. 화면은 Tags.DEADLINE_CHECK 로 안다. */
    static final String OCR_MARK = "\n<!-- 마감일 출처: 그림 글자 읽기(OCR). 원문 확인 필요 -->";

    /**
     * 상세 쪽에서 읽은 것. title·deadline 은 null 일 수 있다.
     * ocr: 마감일을 그림 글자 읽기로 찾았으면 true → "마감 확인 필요" 표시를 붙인다(본문·hwpx·글 있는 PDF 는 false).
     */
    public record Detail(String title, Instant deadline, boolean ocr) {
        public Detail(String title, Instant deadline) {
            this(title, deadline, false);
        }
    }

    /** 공고 하나의 상세 쪽을 받아 읽는다. 쉼(1초)은 읽는 쪽이 요청마다 둔다. */
    @FunctionalInterface
    public interface Reader {
        Detail read(NoticeDraft draft);
    }

    private final NoticeRepository notices;
    private final BidProperties props;
    private final Clock clock;
    /** (출처:공고키) → 마지막으로 상세 쪽을 읽은 시각. */
    private final Map<String, Instant> lastRead = new ConcurrentHashMap<>();

    public DetailDeadlines(NoticeRepository notices, BidProperties props, Clock clock) {
        this.notices = notices;
        this.props = props;
        this.clock = clock;
    }

    public List<NoticeDraft> fill(List<NoticeDraft> drafts, Reader reader) {
        if (drafts.isEmpty()) {
            return drafts;
        }
        Map<String, Notice> stored = new HashMap<>();
        for (Notice n : notices.findBySourceAndSourceKeyIn(drafts.getFirst().source(),
                drafts.stream().map(NoticeDraft::sourceKey).distinct().toList())) {
            stored.put(n.getSourceKey(), n);
        }
        Instant now = clock.instant();
        Instant recent = now.minus(RECENT);
        lastRead.values().removeIf(t -> t.isBefore(recent));
        int reads = 0;
        List<NoticeDraft> out = new ArrayList<>(drafts.size());
        // 같은 글이 공지 행과 일반 행에 두 번 나오면 상세 쪽은 한 번만
        Map<String, NoticeDraft> done = new HashMap<>();
        for (NoticeDraft d : drafts) {
            NoticeDraft same = done.get(d.sourceKey());
            if (same != null) {
                out.add(with(d, same.title(), same.deadlineAt(), same.tags().contains(Tags.DEADLINE_CHECK)));
                continue;
            }
            Notice n = stored.get(d.sourceKey());
            String title = keepFullTitle(d.title(), n == null ? null : n.getTitle());
            if (n != null && n.getDeadlineAt() != null) {
                // 목록 행에는 없는 "마감 확인 필요" 표시도 저장된 그대로 이어 간다(Notice.apply 가 표시도 덮어쓰므로)
                out.add(with(d, title, n.getDeadlineAt(), n.getTags().contains(Tags.DEADLINE_CHECK)));
                continue;
            }
            LocalDate posted = (d.postedAt() == null ? now : d.postedAt()).atZone(props.zone()).toLocalDate();
            // 제목에 "(~27년 1월 6일 마감)" 처럼 마감이 있으면 상세 쪽을 못 읽을 때 이걸 쓴다
            Instant deadline = DeadlineText.extract(d.title(), posted, props.zone());
            boolean ocr = false;
            String readKey = d.source() + ":" + d.sourceKey();
            Instant last = lastRead.get(readKey);
            boolean read = d.detailUrl() != null && reads < MAX_READS
                    && (d.postedAt() == null || d.postedAt().isAfter(recent))
                    && (last == null || !last.plus(RETRY).isAfter(now));
            if (read) {
                reads++;
                lastRead.put(readKey, now);
                try {
                    Detail detail = reader.read(d);
                    if (detail != null) {
                        if (detail.deadline() != null) {
                            deadline = detail.deadline();
                            ocr = detail.ocr();
                        }
                        title = keepFullTitle(title, detail.title());
                    }
                } catch (RuntimeException e) {
                    log.warn("{} 상세 쪽 읽기 실패(마감일 없이 둠): {} {}", d.source(), d.detailUrl(), e.toString());
                }
            }
            NoticeDraft filled = with(d, title, deadline, ocr);
            done.put(d.sourceKey(), filled);
            out.add(filled);
        }
        return out;
    }

    /** 목록 제목이 ".." 로 잘렸고 다른 쪽이 같은 말로 시작하는 더 긴 제목이면 그걸 쓴다. */
    static String keepFullTitle(String listTitle, String full) {
        if (listTitle == null || full == null || !listTitle.endsWith("..")) {
            return listTitle;
        }
        String head = listTitle.substring(0, listTitle.length() - 2).strip();
        String f = full.strip();
        return f.length() > head.length() && f.startsWith(head) && !f.endsWith("..") ? f : listTitle;
    }

    private static NoticeDraft with(NoticeDraft d, String title, Instant deadline, boolean ocr) {
        List<String> tags = d.tags();
        String raw = d.raw();
        if (ocr && !tags.contains(Tags.DEADLINE_CHECK)) {
            tags = new ArrayList<>(tags);
            tags.add(Tags.DEADLINE_CHECK);
            raw = raw == null ? OCR_MARK.strip() : raw + OCR_MARK;
        }
        return new NoticeDraft(d.source(), d.sourceKey(), title, d.organization(), d.demandOrg(), d.kind(), d.region(),
                d.postedAt(), deadline, d.detailUrl(), d.amount(), raw, tags);
    }

    /** 같은 곳에 잇달아 요청할 때 1초 쉼(수집 예절). */
    public static void pause() {
        try {
            Thread.sleep(1000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("상세 쪽 읽기 중단", e);
        }
    }
}
