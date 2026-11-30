package com.emailmessenger.email;

import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.internet.ContentType;
import jakarta.mail.internet.InternetHeaders;
import jakarta.mail.internet.MimeMessage;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Recognizes RFC 3464 delivery status notifications ({@code multipart/report;
 * report-type=delivery-status}) that report a failed delivery, and pulls out
 * the Message-ID of the message that bounced.
 */
class DeliveryReportParser {

    record Failure(String originalMessageId, String error) {}

    Optional<Failure> failure(MimeMessage msg) {
        try {
            Part report = findReport(msg, 0);
            if (report == null) return Optional.empty();
            Multipart parts = (Multipart) report.getContent();

            String error = null;
            boolean failed = false;
            String originalMessageId = null;
            for (int i = 0; i < parts.getCount(); i++) {
                Part part = parts.getBodyPart(i);
                if (part.isMimeType("message/delivery-status")) {
                    for (InternetHeaders fields : fieldGroups(part)) {
                        String action = fields.getHeader("Action", null);
                        if (action != null && action.trim().toLowerCase(Locale.ROOT).startsWith("failed")) {
                            failed = true;
                            if (error == null) error = describe(fields);
                        }
                    }
                } else if (part.isMimeType("message/rfc822")
                        || part.isMimeType("text/rfc822-headers")
                        || part.isMimeType("message/rfc822-headers")) {
                    try (InputStream in = part.getInputStream()) {
                        String id = new InternetHeaders(in).getHeader("Message-ID", null);
                        if (id != null && !id.isBlank()) originalMessageId = unfold(id);
                    }
                }
            }
            if (!failed) return Optional.empty();
            if (originalMessageId == null) originalMessageId = headerOf(msg, "In-Reply-To");
            if (originalMessageId == null) return Optional.empty();
            return Optional.of(new Failure(originalMessageId, error));
        } catch (MessagingException | IOException | ClassCastException e) {
            return Optional.empty();
        }
    }

    private static Part findReport(Part part, int depth) throws MessagingException, IOException {
        if (!part.isMimeType("multipart/*") || depth > 3) return null;
        if (part.isMimeType("multipart/report")) {
            String type = new ContentType(part.getContentType()).getParameter("report-type");
            return "delivery-status".equalsIgnoreCase(type) ? part : null;
        }
        Multipart mp = (Multipart) part.getContent();
        for (int i = 0; i < mp.getCount(); i++) {
            Part found = findReport(mp.getBodyPart(i), depth + 1);
            if (found != null) return found;
        }
        return null;
    }

    /** The per-message group, then one group per recipient (RFC 3464 §2.1). */
    private static List<InternetHeaders> fieldGroups(Part part) throws MessagingException, IOException {
        List<InternetHeaders> groups = new ArrayList<>();
        try (InputStream in = part.getInputStream()) {
            var stream = new ByteArrayInputStream(in.readAllBytes());
            while (stream.available() > 0 && groups.size() < 100) {
                InternetHeaders group = new InternetHeaders(stream);
                if (group.getAllHeaderLines().hasMoreElements()) groups.add(group);
            }
        }
        return groups;
    }

    private static String describe(InternetHeaders fields) {
        String reason = fields.getHeader("Diagnostic-Code", null);
        if (reason == null) reason = fields.getHeader("Status", null);
        if (reason == null) return null;
        reason = unfold(reason);
        int semicolon = reason.indexOf(';');
        if (semicolon >= 0 && semicolon < 12) reason = reason.substring(semicolon + 1).trim();
        String recipient = fields.getHeader("Final-Recipient", null);
        if (recipient != null) {
            recipient = unfold(recipient);
            int sc = recipient.indexOf(';');
            if (sc >= 0) recipient = recipient.substring(sc + 1).trim();
            reason = recipient + ": " + reason;
        }
        return reason.isBlank() ? null : reason;
    }

    private static String headerOf(MimeMessage msg, String name) throws MessagingException {
        String value = msg.getHeader(name, null);
        return value == null || value.isBlank() ? null : unfold(value);
    }

    private static String unfold(String value) {
        return value.replaceAll("\\s+", " ").trim();
    }
}
