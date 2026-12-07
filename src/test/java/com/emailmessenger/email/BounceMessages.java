package com.emailmessenger.email;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

/** Raw RFC 3464 bounce reports for tests. */
final class BounceMessages {

    private BounceMessages() {}

    static MimeMessage failed(String originalMessageId, String recipient, String diagnostic) throws Exception {
        return report(originalMessageId, recipient, "failed", "5.1.1", diagnostic, true);
    }

    static MimeMessage delayed(String originalMessageId, String recipient) throws Exception {
        return report(originalMessageId, recipient, "delayed", "4.4.7", null, true);
    }

    /** Returns the original as text/rfc822-headers or, with {@code headersOnly=false}, as message/rfc822. */
    static MimeMessage report(String originalMessageId, String recipient, String action, String status,
                              String diagnostic, boolean headersOnly) throws Exception {
        String returned = "Message-ID: " + originalMessageId + "\r\n"
                + "From: import-owner@test.com\r\n"
                + "To: " + recipient + "\r\n"
                + "Subject: Hello\r\n";
        String raw = "Message-ID: <bounce-" + System.nanoTime() + "@mx.test>\r\n"
                + "From: Mail Delivery Subsystem <MAILER-DAEMON@mx.test>\r\n"
                + "To: import-owner@test.com\r\n"
                + "Subject: Undelivered Mail Returned to Sender\r\n"
                + "Date: Mon, 7 Dec 2026 10:00:00 +0000\r\n"
                + "MIME-Version: 1.0\r\n"
                + "Content-Type: multipart/report; report-type=delivery-status; boundary=\"B\"\r\n"
                + "\r\n"
                + "--B\r\n"
                + "Content-Type: text/plain\r\n"
                + "\r\n"
                + "Your message could not be delivered.\r\n"
                + "--B\r\n"
                + "Content-Type: message/delivery-status\r\n"
                + "\r\n"
                + "Reporting-MTA: dns; mx.test\r\n"
                + "Arrival-Date: Mon, 7 Dec 2026 09:59:00 +0000\r\n"
                + "\r\n"
                + "Final-Recipient: rfc822; " + recipient + "\r\n"
                + "Action: " + action + "\r\n"
                + "Status: " + status + "\r\n"
                + (diagnostic == null ? "" : "Diagnostic-Code: smtp; " + diagnostic + "\r\n")
                + "\r\n"
                + "--B\r\n"
                + (headersOnly
                    ? "Content-Type: text/rfc822-headers\r\n\r\n" + returned
                    : "Content-Type: message/rfc822\r\n\r\n" + returned + "\r\nOriginal body\r\n")
                + "--B--\r\n";
        return new MimeMessage(Session.getInstance(new Properties()),
                new ByteArrayInputStream(raw.getBytes(StandardCharsets.US_ASCII)));
    }
}
