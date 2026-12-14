package kr.aicoschool.bid.live;

import kr.aicoschool.bid.TestcontainersConfiguration;
import kr.aicoschool.bid.collect.CollectionRun;
import kr.aicoschool.bid.collect.CollectionRunRepository;
import kr.aicoschool.bid.collect.CollectionService;
import kr.aicoschool.bid.notice.Notice;
import kr.aicoschool.bid.notice.NoticeRepository;
import kr.aicoschool.bid.notice.Source;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 진짜 공공 API 로 한 번 수집해 보고 결과를 build/live-report.md 로 남긴다.
 * 평소 테스트에서는 빠지고(./gradlew test), ./gradlew liveCheck 로만 돈다. DB 는 일회용(Testcontainers).
 * 키는 BID_DATA_GO_KR_KEY, BID_KOCCA_KEY 환경 변수.
 */
@Tag("live")
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = "bid.collect.first-lookback-days=2")
class LiveCollectCheck {

    @Autowired CollectionService collection;
    @Autowired CollectionRunRepository runs;
    @Autowired NoticeRepository notices;

    @Test
    void 모든_출처_한_번_수집() throws Exception {
        collection.collectAll();

        DateTimeFormatter f = DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(ZoneId.of("Asia/Seoul"));
        StringBuilder out = new StringBuilder("# 실제 수집 점검\n\n## 출처별 결과\n\n| 출처 | 상태 | 받음 | 새로 | 메시지 |\n|---|---|---|---|---|\n");
        for (CollectionRun r : runs.findAll()) {
            out.append("| ").append(r.getSource().label()).append(" | ").append(r.getStatus()).append(" | ")
                    .append(r.getFetched()).append(" | ").append(r.getInserted()).append(" | ")
                    .append(r.getMessage() == null ? "" : r.getMessage().replace("|", "/").replace("\n", " ")).append(" |\n");
        }
        List<Notice> all = notices.findAll();
        out.append("\n전체 ").append(all.size()).append("건, 제외 ").append(all.stream().filter(Notice::isExcluded).count())
                .append("건, 분야 붙음 ").append(all.stream().filter(n -> !n.getCategories().isEmpty()).count()).append("건\n");
        Map<String, Long> tagCount = all.stream().flatMap(n -> n.getTags().stream())
                .collect(Collectors.groupingBy(t -> t, Collectors.counting()));
        out.append("표시 수: ").append(tagCount).append("\n");

        Map<Source, List<Notice>> bySource = all.stream().collect(Collectors.groupingBy(Notice::getSource));
        for (var e : bySource.entrySet()) {
            out.append("\n## ").append(e.getKey().label()).append(" (").append(e.getValue().size()).append("건, 앞 8건)\n\n")
                    .append("| 제목 | 기관 / 수요기관 | 종류 | 게시 | 마감 | 금액 | 분야 | 표시 | 제외 | 주소 |\n|---|---|---|---|---|---|---|---|---|---|\n");
            e.getValue().stream().sorted(Comparator.comparing(Notice::getId)).limit(8).forEach(n -> out.append("| ")
                    .append(cell(n.getTitle())).append(" | ").append(cell(n.getOrganization())).append(" / ").append(cell(n.getDemandOrg()))
                    .append(" | ").append(cell(n.getKind())).append(" | ")
                    .append(n.getPostedAt() == null ? "-" : f.format(n.getPostedAt())).append(" | ")
                    .append(n.getDeadlineAt() == null ? "-" : f.format(n.getDeadlineAt())).append(" | ")
                    .append(n.getAmount() == null ? "-" : String.format("%,d", n.getAmount())).append(" | ")
                    .append(n.getCategories()).append(" | ").append(n.getTags()).append(" | ")
                    .append(n.isExcluded() ? n.getExcludedBy() : "").append(" | ")
                    .append(n.getDetailUrl() == null ? "-" : "있음").append(" |\n"));
        }
        Files.writeString(Path.of("build/live-report.md"), out);
    }

    private static String cell(String s) {
        return s == null ? "-" : s.replace("|", "/").replace("\n", " ");
    }
}
