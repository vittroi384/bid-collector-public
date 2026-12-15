package kr.aicoschool.bid.report;

import kr.aicoschool.bid.company.CompanyProfileStore;
import kr.aicoschool.bid.config.BidProperties;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

/** 보고 미리 보기(HTML 그대로)·지금 보내기·메일 설정 상태. 관리자만. */
@RestController
@RequestMapping("/api/reports")
@PreAuthorize("hasRole('ADMIN')")
public class ReportController {

    public record Status(boolean mailConfigured, List<String> recipients, boolean dailyReport, boolean monthlyReport) {
    }

    public record Sent(String subject, List<String> to) {
    }

    private final ReportBuilder builder;
    private final ReportMailer mailer;
    private final CompanyProfileStore company;
    private final Clock clock;
    private final BidProperties props;

    public ReportController(ReportBuilder builder, ReportMailer mailer, CompanyProfileStore company, Clock clock, BidProperties props) {
        this.builder = builder;
        this.mailer = mailer;
        this.company = company;
        this.clock = clock;
        this.props = props;
    }

    @GetMapping("/status")
    public Status status() {
        var p = company.get();
        return new Status(mailer.configured(), p.reportRecipients(), p.dailyReport(), p.monthlyReport());
    }

    @GetMapping(value = "/{kind}/preview", produces = MediaType.TEXT_HTML_VALUE)
    public String preview(@PathVariable String kind) {
        return build(kind).html();
    }

    @PostMapping("/{kind}/send")
    public Sent send(@PathVariable String kind) {
        var r = build(kind);
        List<String> to = company.get().reportRecipients();
        mailer.send(r, to);
        return new Sent(r.subject(), to);
    }

    private ReportBuilder.Report build(String kind) {
        return switch (kind) {
            case "daily" -> builder.daily(clock.instant());
            case "monthly" -> builder.monthly(YearMonth.from(LocalDate.ofInstant(clock.instant(), props.zone())).minusMonths(1));
            default -> throw new kr.aicoschool.bid.web.ApiError(org.springframework.http.HttpStatus.NOT_FOUND, "없는 보고예요");
        };
    }
}
