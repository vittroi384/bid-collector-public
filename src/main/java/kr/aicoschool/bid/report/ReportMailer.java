package kr.aicoschool.bid.report;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import kr.aicoschool.bid.company.CompanyProfile;
import kr.aicoschool.bid.company.CompanyProfileStore;
import kr.aicoschool.bid.config.BidProperties;
import kr.aicoschool.bid.web.ApiError;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

/**
 * 보고 메일 보내기. 매일 08:00 일일 보고, 매월 1일 08:05 지난달 월간 보고(회사 정보에서 끄고 켬, 받는 사람도 거기).
 * SMTP(spring.mail.*)가 비어 있으면 보내지 않고 기록만 남긴다 → 화면에 "메일 설정 없음".
 */
@Service
public class ReportMailer {

    private static final Logger log = LoggerFactory.getLogger(ReportMailer.class);

    private final ReportBuilder builder;
    private final CompanyProfileStore company;
    private final ObjectProvider<JavaMailSender> mail;
    private final Clock clock;
    private final BidProperties props;
    private final String host;
    private final String from;

    public ReportMailer(ReportBuilder builder, CompanyProfileStore company, ObjectProvider<JavaMailSender> mail, Clock clock,
                        BidProperties props, @Value("${spring.mail.host:}") String host,
                        @Value("${bid.report.from:sales@example.com}") String from) {
        this.builder = builder;
        this.company = company;
        this.mail = mail;
        this.clock = clock;
        this.props = props;
        this.host = host;
        this.from = from;
    }

    public boolean configured() {
        return host != null && !host.isBlank() && mail.getIfAvailable() != null;
    }

    @Scheduled(cron = "${bid.report.daily-cron:0 0 8 * * *}", zone = "${bid.zone}")
    public void dailyJob() {
        CompanyProfile p = company.get();
        if (p.dailyReport()) {
            trySend(builder.daily(clock.instant()), p.reportRecipients());
        }
    }

    @Scheduled(cron = "${bid.report.monthly-cron:0 5 8 1 * *}", zone = "${bid.zone}")
    public void monthlyJob() {
        CompanyProfile p = company.get();
        if (p.monthlyReport()) {
            trySend(builder.monthly(YearMonth.from(LocalDate.ofInstant(clock.instant(), props.zone())).minusMonths(1)), p.reportRecipients());
        }
    }

    private void trySend(ReportBuilder.Report r, List<String> to) {
        try {
            send(r, to);
        } catch (RuntimeException e) {
            log.warn("보고 메일을 못 보냈어요({}): {}", r.subject(), e.getMessage());
        }
    }

    /** 화면의 "지금 보내기"와 예약 작업이 같이 쓴다. */
    public void send(ReportBuilder.Report r, List<String> to) {
        if (to.isEmpty()) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "받는 사람이 없어요. 회사 정보에서 메일 주소를 적어 주세요");
        }
        if (!configured()) {
            throw new ApiError(HttpStatus.SERVICE_UNAVAILABLE, "메일 보내기 설정(SMTP)이 아직 없어요. 서버 설정에 넣어야 해요");
        }
        JavaMailSender sender = mail.getObject();
        try {
            MimeMessage m = sender.createMimeMessage();
            MimeMessageHelper h = new MimeMessageHelper(m, false, "UTF-8");
            h.setFrom(from, "아코스쿨 영업관리");
            h.setTo(to.toArray(String[]::new));
            h.setSubject(r.subject());
            h.setText(r.html(), true);
            sender.send(m);
            log.info("보고 메일 보냄: {} → {}", r.subject(), to);
        } catch (MessagingException | java.io.UnsupportedEncodingException | MailException e) {
            throw new ApiError(HttpStatus.BAD_GATEWAY, "메일을 못 보냈어요: " + e.getMessage());
        }
    }
}
