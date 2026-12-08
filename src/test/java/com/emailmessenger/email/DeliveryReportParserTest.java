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
        mail.setFrom(new InternetAddress("MAILER-DAEMON@mx.example"));
        mail.setSubject("Undelivered Mail Returned to Sender");
        mail.setText("Plain-text bounce from an old server.");
        mail.saveChanges();

        assertThat(DeliveryReportParser.parse(mail)).isEmpty();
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
