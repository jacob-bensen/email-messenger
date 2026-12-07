package com.emailmessenger.email;

import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.internet.ContentType;
import jakarta.mail.internet.InternetHeaders;
import jakarta.mail.internet.ParseException;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** Reads RFC 3464 delivery status notifications ({@code docs/API.md} §5.6). */
final class DeliveryReportParser {

    private DeliveryReportParser() {}

    /** True for {@code multipart/report; report-type=delivery-status}, judged from headers only. */
    static boolean isDeliveryReport(Part message) throws MessagingException {
        if (!message.isMimeType("multipart/report")) {
            return false;
        }
        try {
            String reportType = new ContentType(message.getContentType()).getParameter("report-type");
            return reportType != null && reportType.equalsIgnoreCase("delivery-status");
        } catch (ParseException e) {
            return false;
        }
    }

    static Optional<DeliveryReport> parse(Part message) throws MessagingException, IOException {
        if (!isDeliveryReport(message) || !(message.getContent() instanceof Multipart parts)) {
            return Optional.empty();
        }
        String originalMessageId = null;
        List<DeliveryReport.FailedRecipient> failed = new ArrayList<>();
        for (int i = 0; i < parts.getCount(); i++) {
            Part part = parts.getBodyPart(i);
            if (part.isMimeType("message/delivery-status")
                    || part.isMimeType("message/global-delivery-status")) {
                failed.addAll(failedRecipients(readText(part)));
            } else if (originalMessageId == null && (part.isMimeType("message/rfc822")
                    || part.isMimeType("text/rfc822-headers")
                    || part.isMimeType("message/global")
                    || part.isMimeType("message/global-headers"))) {
                originalMessageId = returnedMessageId(part);
            }
        }
        return Optional.of(new DeliveryReport(originalMessageId, failed));
    }

    private static String returnedMessageId(Part part) throws MessagingException, IOException {
        try (InputStream in = part.getInputStream()) {
            String id = new InternetHeaders(in).getHeader("Message-ID", null);
            return id == null || id.isBlank() ? null : id.trim();
        }
    }

    private static String readText(Part part) throws MessagingException, IOException {
        try (InputStream in = part.getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /**
     * The status body is header-style field groups separated by blank lines:
     * one per-message group, then one group per recipient.
     */
    static List<DeliveryReport.FailedRecipient> failedRecipients(String body) {
        List<DeliveryReport.FailedRecipient> failed = new ArrayList<>();
        for (Map<String, String> group : fieldGroups(body)) {
            if (!"failed".equalsIgnoreCase(group.get("action"))) {
                continue;
            }
            String address = typedValue(group.getOrDefault("final-recipient", group.get("original-recipient")));
            String reason = typedValue(group.get("diagnostic-code"));
            if (reason == null || reason.isBlank()) {
                reason = group.get("status");
            }
            failed.add(new DeliveryReport.FailedRecipient(
                    address == null ? "unknown recipient" : address,
                    reason == null || reason.isBlank() ? null : reason));
        }
        return failed;
    }

    private static List<Map<String, String>> fieldGroups(String body) {
        List<Map<String, String>> groups = new ArrayList<>();
        Map<String, String> current = new LinkedHashMap<>();
        String lastField = null;
        for (String line : body.replace("\r", "").split("\n", -1)) {
            if (line.isBlank()) {
                if (!current.isEmpty()) {
                    groups.add(current);
                    current = new LinkedHashMap<>();
                }
                lastField = null;
            } else if (Character.isWhitespace(line.charAt(0)) && lastField != null) {
                current.merge(lastField, " " + line.strip(), String::concat);
            } else {
                int colon = line.indexOf(':');
                if (colon > 0) {
                    lastField = line.substring(0, colon).strip().toLowerCase(Locale.ROOT);
                    current.putIfAbsent(lastField, line.substring(colon + 1).strip());
                }
            }
        }
        if (!current.isEmpty()) {
            groups.add(current);
        }
        return groups;
    }

    /** {@code rfc822; bob@example.com} → {@code bob@example.com}. */
    private static String typedValue(String value) {
        if (value == null) {
            return null;
        }
        int semi = value.indexOf(';');
        return (semi >= 0 ? value.substring(semi + 1) : value).strip();
    }
}
