package com.emailmessenger.email;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

class DeliveryStatusParserTest {

    static String bounce(String reportType, String action, String quotedPartType, String extraHeaders) {
        return """
                From: Mail Delivery Subsystem <mailer-daemon@googlemail.com>
                To: ada@example.com
                Subject: Delivery Status Notification (Failure)
                Message-ID: <bounce-1@mx.google.com>
                %sMIME-Version: 1.0
                Content-Type: multipart/report; report-type=%s; boundary="BOUND"

                --BOUND
                Content-Type: text/plain; charset=UTF-8

                Address not found. Your message wasn't delivered to nobody@acme.com.

                --BOUND
                Content-Type: message/delivery-status

                Reporting-MTA: dns; googlemail.com
                Arrival-Date: Mon, 07 Dec 2026 09:00:00 -0800

                Final-Recipient: rfc822; Nobody@Acme.com
                Action: %s
                Status: 5.1.1
                Remote-MTA: dns; mx.acme.com
                Diagnostic-Code: smtp; 550-5.1.1 The email account that you tried to reach
                    does not exist.

                Final-Recipient: rfc822; bob@acme.com
                Action: delivered
                Status: 2.0.0

                --BOUND
                Content-Type: %s

                From: Ada <ada@example.com>
                To: nobody@acme.com, bob@acme.com
                Subject: Lunch
                Message-ID: <sent-42@example.com>

                --BOUND--
                """.formatted(extraHeaders, reportType, action, quotedPartType);
    }

    static MimeMessage mime(String raw) throws Exception {
        return new MimeMessage(Session.getInstance(new Properties()),
                new ByteArrayInputStream(raw.replace("\n", "\r\n").getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void readsFailedRecipientsReasonAndTheQuotedMessageId() throws Exception {
        DeliveryReport report = DeliveryStatusParser.parse(
                mime(bounce("delivery-status", "failed", "text/rfc822-headers", "")));

        assertThat(report).isNotNull();
        assertThat(report.failedRecipients()).containsExactly("nobody@acme.com");
        assertThat(report.reason())
                .isEqualTo("550-5.1.1 The email account that you tried to reach does not exist.");
        assertThat(report.originalMessageIds()).containsExactly("<sent-42@example.com>");
    }

    @Test
    void readsAReturnedFullMessageAndFallsBackToThreadingHeaders() throws Exception {
        DeliveryReport report = DeliveryStatusParser.parse(mime(bounce("\"delivery-status\"", "failed",
                "message/rfc822", "In-Reply-To: <other@example.com>\nReferences: <a@x> <b@x>\n")));

        assertThat(report).isNotNull();
        assertThat(report.originalMessageIds()).containsExactly(
                "<sent-42@example.com>", "<other@example.com>", "<b@x>", "<a@x>");
    }

    @Test
    void ignoresDelayNoticesAndOtherReports() throws Exception {
        assertThat(DeliveryStatusParser.parse(
                mime(bounce("delivery-status", "delayed", "text/rfc822-headers", "")))).isNull();
        assertThat(DeliveryStatusParser.parse(
                mime(bounce("disposition-notification", "failed", "text/rfc822-headers", "")))).isNull();
        assertThat(DeliveryStatusParser.parse(mime("""
                From: bob@acme.com
                Subject: hi
                Content-Type: text/plain

                Hello
                """))).isNull();
    }

    @Test
    void fallsBackToTheStatusCodeWithoutADiagnostic() {
        var blocks = DeliveryStatusParser.fieldBlocks("""
                Reporting-MTA: dns; mx

                Final-Recipient: rfc822; x@y.z
                Action: failed
                Status: 5.2.2
                """);
        assertThat(blocks).hasSize(2);
        assertThat(blocks.get(1)).containsEntry("status", "5.2.2").containsEntry("action", "failed");
    }
}
