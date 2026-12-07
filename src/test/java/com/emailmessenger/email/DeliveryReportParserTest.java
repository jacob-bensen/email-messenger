package com.emailmessenger.email;

import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;

import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

class DeliveryReportParserTest {

    private final DeliveryReportParser parser = new DeliveryReportParser();

    @Test
    void readsFailedRecipientsAndTheReturnedMessageId() throws Exception {
        DeliveryReport report = parser.parse(
                BounceMessages.failed("<orig@test.com>", "Bob@Acme.com", "550 5.1.1 <bob@acme.com>: User   unknown"))
                .orElseThrow();

        assertThat(report.originalMessageIds()).containsExactly("<orig@test.com>");
        assertThat(report.failures()).containsExactly(
                new DeliveryReport.Failure("bob@acme.com", "550 5.1.1 <bob@acme.com>: User unknown"));
        assertThat(report.reason()).isEqualTo("bob@acme.com: 550 5.1.1 <bob@acme.com>: User unknown");
    }

    @Test
    void readsTheMessageIdFromAReturnedFullMessage() throws Exception {
        DeliveryReport report = parser.parse(BounceMessages.report(
                "<full@test.com>", "bob@acme.com", "failed", "5.2.2", null, false)).orElseThrow();

        assertThat(report.originalMessageIds()).containsExactly("<full@test.com>");
        // Without a Diagnostic-Code the Status stands in.
        assertThat(report.reason()).isEqualTo("bob@acme.com: 5.2.2");
    }

    @Test
    void aDelayNoticeIsAReportWithNoFailures() throws Exception {
        DeliveryReport report = parser.parse(BounceMessages.delayed("<orig@test.com>", "bob@acme.com"))
                .orElseThrow();

        assertThat(report.failures()).isEmpty();
    }

    @Test
    void ordinaryMailIsNotAReport() throws Exception {
        MimeMessage msg = new MimeMessage(Session.getInstance(new Properties()));
        msg.setFrom(new InternetAddress("MAILER-DAEMON@mx.test"));
        msg.setSubject("Undelivered Mail Returned to Sender");
        msg.setText("Plain-text bounce");
        msg.saveChanges();

        assertThat(parser.parse(msg)).isEmpty();
    }

    @Test
    void fieldBlocksUnfoldContinuationLines() {
        var blocks = DeliveryReportParser.fieldBlocks(
                "Reporting-MTA: dns; mx\n\nFinal-Recipient: rfc822; a@b.c\nDiagnostic-Code: smtp; 550\n  mailbox full\n");

        assertThat(blocks).hasSize(2);
        assertThat(blocks.get(1).get("diagnostic-code")).isEqualTo("smtp; 550 mailbox full");
    }
}
