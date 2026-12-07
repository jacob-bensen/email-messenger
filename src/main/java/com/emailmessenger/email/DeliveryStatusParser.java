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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Reads bounces: a top-level {@code multipart/report; report-type=delivery-status}
 * with at least one {@code Action: failed} recipient. Delayed, relayed and
 * delivered notices are not failures and yield nothing.
 */
final class DeliveryStatusParser {

    private static final int MAX_STATUS_BYTES = 64 * 1024;

    private DeliveryStatusParser() {}

    /** The report, or null when {@code msg} is not a failure bounce. */
    static DeliveryReport parse(MimeMessage msg) throws MessagingException, IOException {
        if (!msg.isMimeType("multipart/report")) return null;
        String reportType = new ContentType(msg.getContentType()).getParameter("report-type");
        if (!"delivery-status".equalsIgnoreCase(reportType)) return null;
        if (!(msg.getContent() instanceof Multipart report)) return null;

        String statusText = null;
        String quotedMessageId = null;
        for (int i = 0; i < report.getCount(); i++) {
            Part part = report.getBodyPart(i);
            if (part.isMimeType("message/delivery-status") && statusText == null) {
                statusText = readText(part);
            } else if ((part.isMimeType("message/rfc822") || part.isMimeType("text/rfc822-headers"))
                    && quotedMessageId == null) {
                quotedMessageId = quotedMessageId(part);
            }
        }
        if (statusText == null) return null;

        List<String> failed = new ArrayList<>();
        String reason = null;
        List<Map<String, String>> blocks = fieldBlocks(statusText);
        // The first block is per-message (Reporting-MTA …); the rest are per-recipient.
        for (int i = 1; i < blocks.size(); i++) {
            Map<String, String> fields = blocks.get(i);
            if (!"failed".equalsIgnoreCase(fields.getOrDefault("action", "").strip())) continue;
            String recipient = address(fields.getOrDefault("final-recipient",
                    fields.getOrDefault("original-recipient", "")));
            if (recipient == null) continue;
            if (!failed.contains(recipient)) failed.add(recipient);
            if (reason == null) reason = reason(fields);
        }
        if (failed.isEmpty()) return null;

        LinkedHashSet<String> ids = new LinkedHashSet<>();
        if (quotedMessageId != null) ids.add(quotedMessageId);
        String[] inReplyTo = msg.getHeader("In-Reply-To");
        if (inReplyTo != null && inReplyTo.length > 0) ids.addAll(tokens(inReplyTo[0]));
        String[] references = msg.getHeader("References");
        if (references != null && references.length > 0) {
            List<String> refs = tokens(references[0]);
            for (int i = refs.size() - 1; i >= 0; i--) ids.add(refs.get(i));
        }
        return new DeliveryReport(List.copyOf(ids), failed, reason);
    }

    private static String quotedMessageId(Part part) throws MessagingException, IOException {
        try (InputStream in = part.getInputStream()) {
            String[] values = new InternetHeaders(in).getHeader("Message-ID");
            if (values == null || values.length == 0) return null;
            String id = values[0].strip();
            return id.isEmpty() ? null : id;
        }
    }

    private static String readText(Part part) throws MessagingException, IOException {
        try (InputStream in = part.getInputStream()) {
            return new String(in.readNBytes(MAX_STATUS_BYTES), StandardCharsets.UTF_8);
        }
    }

    /** RFC 3464 §2.1: groups of header-style fields separated by blank lines. */
    static List<Map<String, String>> fieldBlocks(String text) {
        List<Map<String, String>> blocks = new ArrayList<>();
        Map<String, String> current = new LinkedHashMap<>();
        String lastKey = null;
        for (String line : text.replace("\r\n", "\n").split("\n", -1)) {
            if (line.isBlank()) {
                if (!current.isEmpty()) blocks.add(current);
                current = new LinkedHashMap<>();
                lastKey = null;
            } else if (Character.isWhitespace(line.charAt(0)) && lastKey != null) {
                current.put(lastKey, current.get(lastKey) + " " + line.strip());
            } else {
                int colon = line.indexOf(':');
                if (colon <= 0) continue;
                lastKey = line.substring(0, colon).strip().toLowerCase(Locale.ROOT);
                current.putIfAbsent(lastKey, line.substring(colon + 1).strip());
            }
        }
        if (!current.isEmpty()) blocks.add(current);
        return blocks;
    }

    /** "rfc822; Bob@Example.com" → "bob@example.com"; null when no address. */
    private static String address(String field) {
        String value = field.contains(";") ? field.substring(field.indexOf(';') + 1) : field;
        value = value.strip();
        if (value.startsWith("<") && value.endsWith(">")) value = value.substring(1, value.length() - 1);
        return value.contains("@") ? value.toLowerCase(Locale.ROOT) : null;
    }

    private static String reason(Map<String, String> fields) {
        String diagnostic = fields.get("diagnostic-code");
        if (diagnostic != null) {
            String text = diagnostic.contains(";")
                    ? diagnostic.substring(diagnostic.indexOf(';') + 1).strip() : diagnostic.strip();
            if (!text.isEmpty()) return text.replaceAll("\\s+", " ");
        }
        String status = fields.get("status");
        return status == null || status.isBlank() ? null : status.strip();
    }

    private static List<String> tokens(String header) {
        List<String> out = new ArrayList<>();
        for (String t : header.strip().split("\\s+")) {
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }
}
