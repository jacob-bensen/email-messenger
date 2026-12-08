package com.emailmessenger.email;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

class BounceParserTest {

    @Test
    void readsFailedRecipientsDiagnosticAndOriginalMessageId() throws Exception {
        BounceParser.DeliveryReport report = BounceParser.parse(dsn("<orig@conexusmail.com>",
                "failed", "Bob@Acme.com", "smtp; 550 5.1.1 <bob@acme.com>: Recipient address rejected:\n"
                        + "    User unknown", "message/rfc822")).orElseThrow();

        assertThat(report.originalMessageId()).isEqualTo("<orig@conexusmail.com>");
        assertThat(report.failed()).isTrue();
        assertThat(report.failedRecipients()).containsExactly("bob@acme.com");
        assertThat(report.error()).isEqualTo(
                "550 5.1.1 <bob@acme.com>: Recipient address rejected: User unknown");
    }

    @Test
    void readsTheOriginalFromHeadersOnlyPartAndFallsBackToStatus() throws Exception {
        BounceParser.DeliveryReport report = BounceParser.parse(dsn("<orig2@conexusmail.com>",
                "failed", "bob@acme.com", null, "text/rfc822-headers")).orElseThrow();

        assertThat(report.originalMessageId()).isEqualTo("<orig2@conexusmail.com>");
        assertThat(report.error()).isEqualTo("Status 5.0.0");
    }

    @Test
    void aDelayReportIsNotAFailure() throws Exception {
        BounceParser.DeliveryReport report = BounceParser.parse(dsn("<orig@conexusmail.com>",
                "delayed", "bob@acme.com", "smtp; 451 try later", "message/rfc822")).orElseThrow();

        assertThat(report.failed()).isFalse();
        assertThat(report.error()).isNull();
    }

    @Test
    void ordinaryMailIsNotAReport() throws Exception {
        MimeMessage plain = new MimeMessage(Session.getInstance(new Properties()));
        plain.setText("hello");
        plain.saveChanges();

        assertThat(BounceParser.parse(plain)).isEmpty();
    }

    /** A Postfix-style RFC 3464 bounce for {@code originalId}. */
    static MimeMessage dsn(String originalId, String action, String recipient, String diagnostic,
                           String originalPartType) throws Exception {
        String raw = """
                From: Mail Delivery System <MAILER-DAEMON@mx.acme.com>
                To: ada@example.com
                Subject: Undelivered Mail Returned to Sender
                Message-ID: <bounce-%1$s@mx.acme.com>
                MIME-Version: 1.0
                Content-Type: multipart/report; report-type=delivery-status; boundary="B"

                --B
                Content-Type: text/plain

                I'm sorry to have to inform you that your message could not be delivered.

                --B
                Content-Type: message/delivery-status

                Reporting-MTA: dns; mx.acme.com
                Arrival-Date: Mon, 7 Dec 2026 10:00:00 +0000

                Final-Recipient: rfc822; %2$s
                Original-Recipient: rfc822;%2$s
                Action: %3$s
                Status: %4$s
                %5$s
                --B
                Content-Type: %6$s

                From: ada@example.com
                To: %2$s
                Subject: Lunch
                Message-ID: %7$s

                --B--
                """.formatted(Math.abs(originalId.hashCode()), recipient, action,
                "failed".equals(action) ? "5.0.0" : "4.0.0",
                diagnostic == null ? "" : "Diagnostic-Code: " + diagnostic + "\n",
                originalPartType, originalId).replace("\n", "\r\n");
        return new MimeMessage(Session.getInstance(new Properties()),
                new ByteArrayInputStream(raw.getBytes(StandardCharsets.UTF_8)));
    }
}
