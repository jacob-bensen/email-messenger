package com.emailmessenger.email;

import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;

import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

class DeliveryReportParserTest {

    @Test
    void readsAFailedReportWithTheReturnedMessage() throws Exception {
        MimeMessage dsn = Bounces.report("<orig-1@conexus.test>", "failed",
                "550 5.1.1 <nobody@acme.com>: Recipient address rejected", "message/rfc822");

        var report = DeliveryReportParser.parse(dsn).orElseThrow();

        assertThat(report.failed()).isTrue();
        assertThat(report.originalMessageId()).isEqualTo("<orig-1@conexus.test>");
        assertThat(report.error()).isEqualTo("550 5.1.1 <nobody@acme.com>: Recipient address rejected");
    }

    @Test
    void readsTheOriginalFromReturnedHeadersAndFallsBackToTheStatusCode() throws Exception {
        MimeMessage dsn = Bounces.report("<orig-2@conexus.test>", "failed (bad mailbox)", null,
                "text/rfc822-headers");

        var report = DeliveryReportParser.parse(dsn).orElseThrow();

        assertThat(report.failed()).isTrue();
        assertThat(report.originalMessageId()).isEqualTo("<orig-2@conexus.test>");
        assertThat(report.error()).isEqualTo("5.1.1");
    }

    @Test
    void aDelayWarningIsAReportButNotAFailure() throws Exception {
        MimeMessage dsn = Bounces.report("<orig-3@conexus.test>", "delayed", "451 try later",
                "text/rfc822-headers");

        var report = DeliveryReportParser.parse(dsn).orElseThrow();

        assertThat(report.failed()).isFalse();
        assertThat(report.error()).isNull();
    }

    @Test
    void ordinaryMailIsNotAReport() throws Exception {
        MimeMessage mail = new MimeMessage(Session.getInstance(new Properties()));
        mail.setFrom(new InternetAddress("alice@acme.com"));
        mail.setSubject("Undelivered Mail Returned to Sender");
        mail.setText("Forwarding this bounce: 550 5.1.1 user unknown.");
        mail.saveChanges();

        assertThat(DeliveryReportParser.parse(mail)).isEmpty();
    }

    @Test
    void readsAPlainTextBounce() throws Exception {
        var report = DeliveryReportParser.parse(Bounces.plainText("<orig-5@conexus.test>")).orElseThrow();

        assertThat(report.failed()).isTrue();
        assertThat(report.originalMessageId()).isEqualTo("<orig-5@conexus.test>");
        assertThat(report.error()).isEqualTo("Remote host said: 550 5.1.1 <nobody@acme.com>: user unknown");
    }

    @Test
    void aPlainTextBounceWithoutQuotedHeadersFallsBackToInReplyTo() throws Exception {
        MimeMessage mail = new MimeMessage(Session.getInstance(new Properties()));
        mail.setFrom(new InternetAddress("postmaster@corp.example"));
        mail.setSubject("Undeliverable: Hello");
        mail.setHeader("In-Reply-To", "<orig-6@conexus.test>");
        mail.setText("Delivery has failed to these recipients or groups:\n\nnobody@acme.com\n");
        mail.saveChanges();

        var report = DeliveryReportParser.parse(mail).orElseThrow();

        assertThat(report.failed()).isTrue();
        assertThat(report.originalMessageId()).isEqualTo("<orig-6@conexus.test>");
        assertThat(report.error()).isNull();
    }

    @Test
    void aPlainTextDelayWarningIsAReportButNotAFailure() {
        var report = DeliveryReportParser.plainTextBounce("MAILER-DAEMON@mx.example",
                "Warning: could not send message for past 4 hours", "451 4.4.1 try later\n"
                        + "Message-ID: <orig-7@conexus.test>", null).orElseThrow();

        assertThat(report.failed()).isFalse();
        assertThat(report.originalMessageId()).isNull();
    }

    @Test
    void aBounceNeedsBothTheSenderAndTheSubject() {
        assertThat(DeliveryReportParser.looksLikeBounce("mailer-daemon@mx.example", "failure notice")).isTrue();
        assertThat(DeliveryReportParser.looksLikeBounce("Postmaster@corp.example",
                "Delivery Status Notification (Failure)")).isTrue();
        assertThat(DeliveryReportParser.looksLikeBounce("postmaster@corp.example", "Your DMARC report"))
                .isFalse();
        assertThat(DeliveryReportParser.looksLikeBounce("alice@acme.com", "failure notice")).isFalse();
        assertThat(DeliveryReportParser.looksLikeBounce(null, "failure notice")).isFalse();
    }

    @Test
    void foldedFieldsAreJoined() {
        var blocks = DeliveryReportParser.fieldBlocks(
                "Reporting-MTA: dns; mx\r\n\r\nAction: failed\r\nDiagnostic-Code: smtp; 550 first\r\n  second\r\n");

        assertThat(blocks).hasSize(2);
        assertThat(blocks.get(1).get(1)).containsExactly("diagnostic-code", "smtp; 550 first second");
    }

    @Test
    void longDiagnosticsAreCapped() throws Exception {
        MimeMessage dsn = Bounces.report("<orig-4@conexus.test>", "failed", "550 " + "x".repeat(700),
                "text/rfc822-headers");

        assertThat(DeliveryReportParser.parse(dsn).orElseThrow().error())
                .hasSize(DeliveryReportParser.MAX_ERROR_LENGTH)
                .startsWith("550 xxx");
    }
}
