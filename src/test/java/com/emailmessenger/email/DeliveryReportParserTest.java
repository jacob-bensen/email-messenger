package com.emailmessenger.email;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

class DeliveryReportParserTest {

    private final DeliveryReportParser parser = new DeliveryReportParser();

    static String dsn(String action, String originalPartType, String originalMessageId) {
        return """
                From: Mail Delivery Subsystem <mailer-daemon@relay.example>
                To: owner@test.com
                Subject: Undelivered Mail Returned to Sender
                Message-ID: <bounce-1@relay.example>
                MIME-Version: 1.0
                Content-Type: multipart/report; report-type=delivery-status; boundary="B"

                --B
                Content-Type: text/plain

                Your message could not be delivered.

                --B
                Content-Type: message/delivery-status

                Reporting-MTA: dns; relay.example

                Final-Recipient: rfc822; nobody@acme.com
                Action: %s
                Status: 5.1.1
                Diagnostic-Code: smtp; 550 5.1.1 <nobody@acme.com>:
                 Recipient address rejected: User unknown

                --B
                Content-Type: %s

                From: owner@test.com
                To: nobody@acme.com
                Subject: Hello
                Message-ID: %s

                Hi there
                --B--
                """.formatted(action, originalPartType, originalMessageId);
    }

    static MimeMessage mime(String raw) throws Exception {
        return new MimeMessage(Session.getInstance(new Properties()),
                new ByteArrayInputStream(raw.replace("\n", "\r\n").getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void failedReportYieldsOriginalMessageIdAndReason() throws Exception {
        var failure = parser.failure(mime(dsn("failed", "text/rfc822-headers", "<orig-1@conexusmail.com>")));

        assertThat(failure).isPresent();
        assertThat(failure.get().originalMessageId()).isEqualTo("<orig-1@conexusmail.com>");
        assertThat(failure.get().error()).isEqualTo(
                "nobody@acme.com: 550 5.1.1 <nobody@acme.com>: Recipient address rejected: User unknown");
    }

    @Test
    void readsTheOriginalFromAnAttachedMessage() throws Exception {
        var failure = parser.failure(mime(dsn("failed", "message/rfc822", "<orig-2@conexusmail.com>")));

        assertThat(failure).map(DeliveryReportParser.Failure::originalMessageId)
                .contains("<orig-2@conexusmail.com>");
    }

    @Test
    void delayedOrDeliveredReportsAreNotFailures() throws Exception {
        assertThat(parser.failure(mime(dsn("delayed", "text/rfc822-headers", "<o@x>")))).isEmpty();
        assertThat(parser.failure(mime(dsn("delivered", "text/rfc822-headers", "<o@x>")))).isEmpty();
    }

    @Test
    void ordinaryMailIsNotAReport() throws Exception {
        var raw = """
                From: ada@acme.com
                To: owner@test.com
                Subject: Lunch
                Message-ID: <lunch@acme.com>

                Pizza?
                """;
        assertThat(parser.failure(mime(raw))).isEmpty();
    }
}
