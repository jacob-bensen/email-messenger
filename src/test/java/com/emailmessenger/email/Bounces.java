package com.emailmessenger.email;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

/** Raw RFC 3464 delivery reports, shaped like the ones Postfix and Gmail send. */
final class Bounces {

    private Bounces() {}

    /**
     * @param returnedPart {@code message/rfc822} or {@code text/rfc822-headers}
     * @param action       the recipient block's {@code Action} value
     */
    static MimeMessage report(String originalId, String action, String diagnostic, String returnedPart)
            throws Exception {
        String diagnosticLine = diagnostic == null ? "" : "Diagnostic-Code: smtp; " + diagnostic + "\r\n";
        String raw = """
                From: Mail Delivery System <MAILER-DAEMON@mx.example>\r
                To: owner@test.com\r
                Subject: Undelivered Mail Returned to Sender\r
                Message-ID: <bounce-%s@mx.example>\r
                MIME-Version: 1.0\r
                Content-Type: multipart/report; report-type=delivery-status;\r
                \tboundary="BOUNDARY"\r
                \r
                --BOUNDARY\r
                Content-Type: text/plain; charset=us-ascii\r
                \r
                I'm sorry to have to inform you that your message could not be delivered.\r
                \r
                --BOUNDARY\r
                Content-Type: message/delivery-status\r
                \r
                Reporting-MTA: dns; mx.example\r
                Arrival-Date: Tue, 8 Dec 2026 09:00:00 +0000\r
                \r
                Final-Recipient: rfc822; nobody@acme.com\r
                Original-Recipient: rfc822;nobody@acme.com\r
                Action: %s\r
                Status: 5.1.1\r
                Remote-MTA: dns; mx.acme.com\r
                %s\r
                --BOUNDARY\r
                Content-Type: %s\r
                \r
                From: owner@test.com\r
                To: nobody@acme.com\r
                Subject: Hello\r
                Message-ID: %s\r
                \r
                Hi there.\r
                \r
                --BOUNDARY--\r
                """.formatted(Math.abs(originalId.hashCode()), action, diagnosticLine, returnedPart,
                originalId);
        return new MimeMessage(Session.getInstance(new Properties()),
                new ByteArrayInputStream(raw.getBytes(StandardCharsets.US_ASCII)));
    }
}
