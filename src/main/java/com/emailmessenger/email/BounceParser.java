package com.emailmessenger.email;

import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.internet.ContentType;
import jakarta.mail.internet.InternetHeaders;
import jakarta.mail.internet.MimeMessage;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Reads RFC 3464 delivery status notifications ({@code multipart/report;
 * report-type=delivery-status}) into the Message-ID of the bounced original
 * and the recipients that failed (API.md §5.6 {@code delivery}). Free-form
 * bounces without a report part are not recognised.
 */
final class BounceParser {

    /**
     * @param originalMessageId Message-ID of the bounced message, with angle brackets
     * @param failedRecipients  lower-case addresses whose {@code Action} is {@code failed}
     * @param error             the first failed recipient's diagnostic, else its status, else null
     */
    record DeliveryReport(String originalMessageId, List<String> failedRecipients, String error) {
        boolean failed() {
            return !failedRecipients.isEmpty();
        }
    }

    private BounceParser() {}

    /** The report, or empty when {@code msg} is not a DSN or names no original Message-ID. */
    static Optional<DeliveryReport> parse(MimeMessage msg) throws MessagingException, IOException {
        if (!msg.isMimeType("multipart/report")) return Optional.empty();
        String reportType = new ContentType(msg.getContentType()).getParameter("report-type");
        if (!"delivery-status".equalsIgnoreCase(reportType)) return Optional.empty();
        if (!(msg.getContent() instanceof Multipart report)) return Optional.empty();

        String originalId = null;
        List<String> failed = new ArrayList<>();
        String error = null;
        for (int i = 0; i < report.getCount(); i++) {
            Part part = report.getBodyPart(i);
            if (part.isMimeType("message/delivery-status")) {
                for (Map<String, String> fields : recipientBlocks(readText(part))) {
                    if (!"failed".equalsIgnoreCase(fields.get("action"))) continue;
                    String recipient = address(fields.getOrDefault("final-recipient",
                            fields.get("original-recipient")));
                    if (recipient != null && !failed.contains(recipient)) failed.add(recipient);
                    if (error == null) error = reason(fields);
                }
            } else if (originalId == null
                    && (part.isMimeType("message/rfc822") || part.isMimeType("text/rfc822-headers"))) {
                try (InputStream in = part.getInputStream()) {
                    originalId = clean(new InternetHeaders(in).getHeader("Message-ID", null));
                }
            }
        }
        if (originalId == null) {
            // Some MTAs attach no original but thread the report to it.
            originalId = clean(firstHeader(msg, "In-Reply-To"));
        }
        if (originalId == null) return Optional.empty();
        return Optional.of(new DeliveryReport(originalId, List.copyOf(failed), error));
    }

    private static String readText(Part part) throws MessagingException, IOException {
        try (InputStream in = part.getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** The per-recipient field groups: every blank-line separated block after the first. */
    static List<Map<String, String>> recipientBlocks(String body) {
        String[] blocks = body.replace("\r\n", "\n").strip().split("\n[ \t]*\n");
        List<Map<String, String>> result = new ArrayList<>();
        for (int b = 1; b < blocks.length; b++) {
            Map<String, String> fields = new LinkedHashMap<>();
            String name = null;
            for (String line : blocks[b].split("\n")) {
                if (!line.isEmpty() && Character.isWhitespace(line.charAt(0)) && name != null) {
                    fields.merge(name, " " + line.strip(), String::concat);
                    continue;
                }
                int colon = line.indexOf(':');
                if (colon <= 0) continue;
                name = line.substring(0, colon).strip().toLowerCase(Locale.ROOT);
                fields.putIfAbsent(name, line.substring(colon + 1).strip());
            }
            if (!fields.isEmpty()) result.add(fields);
        }
        return result;
    }

    private static String reason(Map<String, String> fields) {
        String diagnostic = withoutType(fields.get("diagnostic-code"));
        if (diagnostic != null && !diagnostic.isBlank()) return diagnostic;
        String status = fields.get("status");
        return status == null || status.isBlank() ? null : "Status " + status;
    }

    /** {@code "rfc822; <Bob@X.com>"} → {@code "bob@x.com"}. */
    private static String address(String typed) {
        String value = withoutType(typed);
        if (value == null) return null;
        value = value.replace("<", "").replace(">", "").strip().toLowerCase(Locale.ROOT);
        return value.contains("@") ? value : null;
    }

    private static String withoutType(String typed) {
        if (typed == null) return null;
        int semi = typed.indexOf(';');
        return (semi >= 0 ? typed.substring(semi + 1) : typed).strip();
    }

    private static String firstHeader(MimeMessage msg, String name) throws MessagingException {
        String[] values = msg.getHeader(name);
        return values == null || values.length == 0 ? null : values[0];
    }

    private static String clean(String messageId) {
        if (messageId == null || messageId.isBlank()) return null;
        return messageId.strip();
    }
}
