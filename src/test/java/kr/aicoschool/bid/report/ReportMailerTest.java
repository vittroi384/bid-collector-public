package kr.aicoschool.bid.report;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import kr.aicoschool.bid.company.CompanyProfile;
import kr.aicoschool.bid.company.CompanyProfileStore;
import kr.aicoschool.bid.config.BidProperties;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.javamail.JavaMailSender;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class ReportMailerTest {

    @SuppressWarnings("unchecked")
    @Test
    void 켜져_있으면_받는_사람_모두에게_HTML_로_보낸다_꺼져_있으면_안_보냄() throws Exception {
        JavaMailSender sender = mock(JavaMailSender.class);
        when(sender.createMimeMessage()).thenAnswer(i -> new MimeMessage(Session.getInstance(new Properties())));
        ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(sender);
        when(provider.getObject()).thenReturn(sender);
        ReportBuilder builder = mock(ReportBuilder.class);
        when(builder.daily(any())).thenReturn(new ReportBuilder.Report("[입찰공고] 일일 보고", "<p>안녕</p>"));
        CompanyProfileStore store = mock(CompanyProfileStore.class);
        when(store.get()).thenReturn(new CompanyProfile(List.of(), List.of(), List.of(), List.of("sales@example.com", "dev@example.com"),
                true, false, null, null));
        var props = new BidProperties(ZoneId.of("Asia/Seoul"), new BidProperties.Collect("", 7, 60), new BidProperties.Keys("", "", ""));
        var mailer = new ReportMailer(builder, store, provider, Clock.fixed(Instant.parse("2026-12-15T23:00:00Z"), ZoneOffset.UTC),
                props, "smtp.example.com", "sales@example.com");

        mailer.dailyJob();
        ArgumentCaptor<MimeMessage> sent = ArgumentCaptor.forClass(MimeMessage.class);
        verify(sender).send(sent.capture());
        MimeMessage m = sent.getValue();
        m.saveChanges();
        assertThat(m.getSubject()).isEqualTo("[입찰공고] 일일 보고");
        assertThat(m.getAllRecipients()).extracting(Object::toString).containsExactly("sales@example.com", "dev@example.com");
        assertThat(m.getFrom()[0].toString()).contains("sales@example.com");
        assertThat(m.getContentType()).startsWith("text/html");

        mailer.monthlyJob();   // 월간은 꺼 둠
        verify(builder, never()).monthly(any());
    }
}
