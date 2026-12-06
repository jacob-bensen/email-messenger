package com.emailmessenger.email;

import jakarta.mail.BodyPart;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.internet.ContentType;
import jakarta.mail.internet.InternetHeaders;
import jakarta.mail.internet.MimeMessage;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Properties;

/**
 * Reads RFC 3464 delivery status notifications ("bounces"):
 * {@code multipart/report; report-type=delivery-status} with a
 * {@code message/delivery-status} part and the original message (or its
 * headers) attached. Only {@code Action: failed} recipients count; delayed
 * and delivered reports are ignored. Non-standard bounces (plain-text
 * notices without a report part) are not recognized.
 */
class DeliveryReportParser {

    static final int MAX_REASON_CHARS = 300;

    record FailedRecipient(String email, String status, String diagnostic) {}

    record DeliveryFailure(String originalMessageId, List<FailedRecipient> recipients) {

        /** The sentence shown on the bubble ({@code docs/API.md} §5.6 {@code deliveryError}). */
        String describe() {
            var parts = new ArrayList<String>();
            for (FailedRecipient r : recipients) {
                String reason = r.diagnostic() != null ? r.diagnostic() : r.status();
                parts.add(reason == null || reason.isBlank()
                        ? r.email()
                        : r.email() + ": " + reason);
            }
            String text = "Not delivered to " + String.join("; ", parts);
            return text.length() > MAX_REASON_CHARS
                    ? text.substring(0, MAX_REASON_CHARS - 1) + "…"
                    : text;
        }
    }

    private static final Session SESSION = Session.getInstance(new Properties());

    Optional<DeliveryFailure> parse(MimeMessage message) {
        try {
            Part report = findReport(message, 0);
            if (report == null) {
                return Optional.empty();
            }
            Multipart parts = (Multipart) report.getContent();
            List<FailedRecipient> failed = List.of();
            String originalMessageId = null;
            for (int i = 0; i < parts.getCount(); i++) {
                BodyPart part = parts.getBodyPart(i);
                if (part.isMimeType("message/delivery-status")) {
                    failed = failedRecipients(readText(part));
                } else if (part.isMimeType("message/rfc822")) {
                    try (InputStream in = part.getInputStream()) {
                        originalMessageId = trimToNull(new MimeMessage(SESSION, in).getMessageID());
                    }
                } else if (part.isMimeType("text/rfc822-headers")) {
                    try (InputStream in = part.getInputStream()) {
                        originalMessageId = trimToNull(
                                new InternetHeaders(in).getHeader("Message-ID", null));
                    }
                }
            }
            if (originalMessageId == null || failed.isEmpty()) {
                return Optional.empty();
            }
            return Optional.of(new DeliveryFailure(originalMessageId, failed));
        } catch (MessagingException | IOException | RuntimeException e) {
            // A malformed report is just mail: the caller imports it as usual.
            return Optional.empty();
        }
    }

    /** The report part, at the top or one level down (some relays wrap it in multipart/mixed). */
    private Part findReport(Part part, int depth) throws MessagingException, IOException {
        if (part.isMimeType("multipart/report")) {
            String reportType = new ContentType(part.getContentType()).getParameter("report-type");
            return "delivery-status".equalsIgnoreCase(reportType) ? part : null;
        }
        if (depth == 0 && part.isMimeType("multipart/*")) {
            Multipart mp = (Multipart) part.getContent();
            for (int i = 0; i < mp.getCount(); i++) {
                Part found = findReport(mp.getBodyPart(i), depth + 1);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static String readText(Part part) throws MessagingException, IOException {
        try (InputStream in = part.getInputStream()) {
            return new String(in.readNBytes(64 * 1024), StandardCharsets.UTF_8);
        }
    }

    /**
     * Per-recipient field groups follow the per-message group, separated by
     * blank lines; header-style folding (continuation lines start with
     * whitespace) is unfolded first.
     */
    static List<FailedRecipient> failedRecipients(String deliveryStatus) {
        String unfolded = deliveryStatus.replace("\r\n", "\n").replaceAll("\n[ \t]+", " ");
        var failed = new ArrayList<FailedRecipient>();
        for (String block : unfolded.split("\n\\s*\n")) {
            String action = null;
            String recipient = null;
            String status = null;
            String diagnostic = null;
            for (String line : block.split("\n")) {
                int colon = line.indexOf(':');
                if (colon <= 0) {
                    continue;
                }
                String name = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
                String value = line.substring(colon + 1).trim();
                switch (name) {
                    case "action" -> action = value.toLowerCase(Locale.ROOT);
                    case "final-recipient" -> recipient = afterType(value);
                    case "original-recipient" -> {
                        if (recipient == null) recipient = afterType(value);
                    }
                    case "status" -> status = value;
                    case "diagnostic-code" -> diagnostic = afterType(value);
                    default -> { }
                }
            }
            if ("failed".equals(action) && recipient != null && !recipient.isBlank()) {
                failed.add(new FailedRecipient(recipient.toLowerCase(Locale.ROOT), status, diagnostic));
            }
        }
        return failed;
    }

    /** {@code "rfc822; ada@acme.com"} → {@code "ada@acme.com"}. */
    private static String afterType(String value) {
        int semi = value.indexOf(';');
        String v = semi >= 0 ? value.substring(semi + 1).trim() : value.trim();
        if (v.startsWith("<") && v.endsWith(">")) {
            v = v.substring(1, v.length() - 1);
        }
        return v.isEmpty() ? null : v;
    }

    private static String trimToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
