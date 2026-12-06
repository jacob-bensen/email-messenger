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

    static String bounce(String action, String originalPartType, String originalMessageId) {
        String original = "message/rfc822".equals(originalPartType)
                ? """
                  Message-ID: %s
                  From: ada@example.com
                  To: bob@acme.com
                  Subject: Plans

                  Hello?
                  """.formatted(originalMessageId)
                : """
                  Message-ID: %s
                  From: ada@example.com
                  Subject: Plans
                  """.formatted(originalMessageId);
        return """
                Message-ID: <dsn-%s@mx.example.com>
                From: Mail Delivery Subsystem <mailer-daemon@example.com>
                To: ada@example.com
                Subject: Delivery Status Notification (Failure)
                MIME-Version: 1.0
                Content-Type: multipart/report; report-type=delivery-status; boundary="B"

                --B
                Content-Type: text/plain

                Your message wasn't delivered to bob@acme.com.

                --B
                Content-Type: message/delivery-status

                Reporting-MTA: dns; mx.example.com

                Final-Recipient: rfc822; bob@acme.com
                Action: %s
                Status: 5.1.1
                Diagnostic-Code: smtp; 550 5.1.1 The email account that you tried
                 to reach does not exist

                --B
                Content-Type: %s

                %s
                --B--
                """.formatted(Math.abs(originalMessageId.hashCode()), action, originalPartType, original)
                .replace("\n", "\r\n");
    }

    static MimeMessage mime(String raw) throws Exception {
        return new MimeMessage(Session.getInstance(new Properties()),
                new ByteArrayInputStream(raw.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void readsAFailedReportWithTheOriginalMessageAttached() throws Exception {
        var failure = parser.parse(mime(bounce("failed", "message/rfc822", "<orig-1@example.com>")));

        assertThat(failure).isPresent();
        assertThat(failure.get().originalMessageId()).isEqualTo("<orig-1@example.com>");
        assertThat(failure.get().recipients()).singleElement().satisfies(r -> {
            assertThat(r.email()).isEqualTo("bob@acme.com");
            assertThat(r.status()).isEqualTo("5.1.1");
            assertThat(r.diagnostic())
                    .isEqualTo("550 5.1.1 The email account that you tried to reach does not exist");
        });
        assertThat(failure.get().describe()).isEqualTo(
                "Not delivered to bob@acme.com: 550 5.1.1 The email account that you tried to reach does not exist");
    }

    @Test
    void readsTheOriginalMessageIdFromAttachedHeadersOnly() throws Exception {
        var failure = parser.parse(mime(bounce("failed", "text/rfc822-headers", "<orig-2@example.com>")));

        assertThat(failure).map(DeliveryReportParser.DeliveryFailure::originalMessageId)
                .contains("<orig-2@example.com>");
    }

    @Test
    void ignoresDelayedAndDeliveredReports() throws Exception {
        assertThat(parser.parse(mime(bounce("delayed", "message/rfc822", "<orig-3@example.com>")))).isEmpty();
        assertThat(parser.parse(mime(bounce("delivered", "message/rfc822", "<orig-4@example.com>")))).isEmpty();
    }

    @Test
    void ordinaryMailIsNotAReport() throws Exception {
        MimeMessage plain = mime("""
                Message-ID: <hi@example.com>
                From: bob@acme.com
                To: ada@example.com
                Subject: Hi

                Action: failed
                """.replace("\n", "\r\n"));

        assertThat(parser.parse(plain)).isEmpty();
    }

    @Test
    void usesTheStatusCodeWhenThereIsNoDiagnosticAndCapsLongReasons() {
        var recipients = DeliveryReportParser.failedRecipients("""
                Reporting-MTA: dns; mx

                Final-Recipient: rfc822;<Carol@Acme.com>
                Action: failed
                Status: 5.2.2
                """);
        var failure = new DeliveryReportParser.DeliveryFailure("<x@y>", recipients);
        assertThat(failure.describe()).isEqualTo("Not delivered to carol@acme.com: 5.2.2");

        var longOne = new DeliveryReportParser.DeliveryFailure("<x@y>", java.util.List.of(
                new DeliveryReportParser.FailedRecipient("a@b.c", "5.0.0", "x".repeat(500))));
        assertThat(longOne.describe()).hasSize(DeliveryReportParser.MAX_REASON_CHARS).endsWith("…");
    }
}
