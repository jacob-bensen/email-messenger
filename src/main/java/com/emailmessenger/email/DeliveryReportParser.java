package com.emailmessenger.email;

import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.internet.ContentType;
import jakarta.mail.internet.InternetHeaders;
import jakarta.mail.internet.MimeMessage;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Recognises RFC 3464 bounce reports ({@code multipart/report;
 * report-type=delivery-status}) and reads which recipients failed and which
 * message they were about. Non-standard bounces (plain-text daemon notices)
 * are not recognised and import as ordinary mail.
 */
class DeliveryReportParser {

    private static final int MAX_STATUS_BYTES = 64 * 1024;

    Optional<DeliveryReport> parse(MimeMessage msg) throws MessagingException, IOException {
        if (!msg.isMimeType("multipart/report")) return Optional.empty();
        String reportType = new ContentType(msg.getContentType()).getParameter("report-type");
        if (reportType == null || !reportType.toLowerCase(Locale.ROOT).contains("delivery-status")) {
            return Optional.empty();
        }
        if (!(msg.getContent() instanceof Multipart parts)) return Optional.empty();

        Set<String> originalIds = new LinkedHashSet<>();
        List<DeliveryReport.Failure> failures = new ArrayList<>();
        for (int i = 0; i < parts.getCount(); i++) {
            Part part = parts.getBodyPart(i);
            if (part.isMimeType("message/delivery-status") || part.isMimeType("message/global-delivery-status")) {
                failures.addAll(readFailures(part));
            } else if (part.isMimeType("message/rfc822") || part.isMimeType("message/global")
                    || part.isMimeType("text/rfc822-headers") || part.isMimeType("message/global-headers")) {
                String id = returnedMessageId(part);
                if (id != null) originalIds.add(id);
            }
        }
        String inReplyTo = firstHeader(msg, "In-Reply-To");
        if (inReplyTo != null) originalIds.add(inReplyTo);
        String references = firstHeader(msg, "References");
        if (references != null) {
            for (String ref : references.trim().split("\\s+")) {
                if (!ref.isEmpty()) originalIds.add(ref);
            }
        }
        return Optional.of(new DeliveryReport(List.copyOf(originalIds), failures));
    }

    /** Per-recipient blocks whose Action is "failed" (the per-message block has no Action). */
    private List<DeliveryReport.Failure> readFailures(Part part) throws MessagingException, IOException {
        String text;
        try (InputStream in = part.getInputStream()) {
            text = new String(in.readNBytes(MAX_STATUS_BYTES), StandardCharsets.UTF_8);
        }
        List<DeliveryReport.Failure> failures = new ArrayList<>();
        for (Map<String, String> block : fieldBlocks(text)) {
            if (!"failed".equalsIgnoreCase(block.getOrDefault("action", "").trim())) continue;
            String recipient = typedValue(block.getOrDefault("final-recipient", block.get("original-recipient")));
            String diagnostic = typedValue(block.get("diagnostic-code"));
            if (diagnostic == null) diagnostic = blankToNull(block.get("status"));
            failures.add(new DeliveryReport.Failure(
                    recipient == null ? null : recipient.toLowerCase(Locale.ROOT), diagnostic));
        }
        return failures;
    }

    /** Blank-line separated groups of "Name: value" fields, folded lines unfolded, names lowercased. */
    static List<Map<String, String>> fieldBlocks(String text) {
        List<Map<String, String>> blocks = new ArrayList<>();
        Map<String, String> current = new LinkedHashMap<>();
        String lastName = null;
        for (String line : text.replace("\r\n", "\n").split("\n", -1)) {
            if (line.isBlank()) {
                if (!current.isEmpty()) blocks.add(current);
                current = new LinkedHashMap<>();
                lastName = null;
            } else if (Character.isWhitespace(line.charAt(0)) && lastName != null) {
                current.merge(lastName, " " + line.trim(), String::concat);
            } else {
                int colon = line.indexOf(':');
                if (colon <= 0) continue;
                lastName = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
                current.putIfAbsent(lastName, line.substring(colon + 1).trim());
            }
        }
        if (!current.isEmpty()) blocks.add(current);
        return blocks;
    }

    /** "rfc822; ada@acme.com" → "ada@acme.com"; whitespace collapsed. */
    private static String typedValue(String value) {
        if (value == null) return null;
        int semi = value.indexOf(';');
        String bare = semi >= 0 && semi < 16 ? value.substring(semi + 1) : value;
        return blankToNull(bare.replaceAll("\\s+", " ").trim());
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private String returnedMessageId(Part part) throws MessagingException, IOException {
        if (part.isMimeType("message/rfc822") || part.isMimeType("message/global")) {
            Object content = part.getContent();
            if (content instanceof Message returned) {
                String[] ids = returned.getHeader("Message-ID");
                return ids != null && ids.length > 0 ? blankToNull(ids[0]) : null;
            }
        }
        byte[] raw;
        try (InputStream in = part.getInputStream()) {
            raw = in.readNBytes(MAX_STATUS_BYTES);
        }
        InternetHeaders headers = new InternetHeaders(new ByteArrayInputStream(raw));
        String[] ids = headers.getHeader("Message-ID");
        return ids != null && ids.length > 0 ? blankToNull(ids[0]) : null;
    }

    private static String firstHeader(MimeMessage msg, String name) throws MessagingException {
        String[] values = msg.getHeader(name);
        return values != null && values.length > 0 ? blankToNull(values[0]) : null;
    }
}
