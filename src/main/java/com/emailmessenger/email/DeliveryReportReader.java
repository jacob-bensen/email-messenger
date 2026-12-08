package com.emailmessenger.email;

import jakarta.mail.Address;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.internet.ContentType;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.InternetHeaders;
import jakarta.mail.internet.MimeMessage;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Recognizes bounce mail — RFC 3464 {@code multipart/report;
 * report-type=delivery-status}, or anything from {@code mailer-daemon@} /
 * {@code postmaster@} — and reads which message it is about and whether it
 * reports a failure ({@code docs/API.md} §5.6 {@code delivery}).
 */
class DeliveryReportReader {

    static final int MAX_ERROR_LENGTH = 300;

    /**
     * @param originalMessageIds candidates for the bounced message's
     *                           Message-ID, most reliable first
     * @param failed             a recipient failed (not just a delay warning)
     * @param error              {@code "<recipient>: <diagnostic>"}, or null
     */
    record DeliveryReport(List<String> originalMessageIds, boolean failed, String error) {}

    private record Recipient(String address, String action, String status, String diagnostic) {}

    Optional<DeliveryReport> read(MimeMessage message) throws MessagingException, IOException {
        boolean report = isDeliveryStatusReport(message);
        if (!report && !fromMailDaemon(message)) {
            return Optional.empty();
        }
        List<Recipient> recipients = new ArrayList<>();
        Set<String> ids = new LinkedHashSet<>();
        walk(message, recipients, ids);
        // Some MTAs thread the bounce onto the original instead of attaching it.
        addHeader(message, "In-Reply-To", ids);
        String[] refs = message.getHeader("References");
        if (refs != null && refs.length > 0) {
            String[] split = refs[0].trim().split("\\s+");
            for (int i = split.length - 1; i >= 0; i--) {
                addId(split[i], ids);
            }
        }

        boolean failed;
        String error = null;
        if (recipients.isEmpty()) {
            // No machine-readable status: a daemon message is a failure unless
            // it says it is only a delay warning.
            String subject = message.getSubject() == null ? "" : message.getSubject().toLowerCase(Locale.ROOT);
            failed = !subject.contains("delay") && !subject.contains("warning");
        } else {
            Recipient failure = recipients.stream()
                    .filter(r -> "failed".equalsIgnoreCase(r.action()))
                    .findFirst().orElse(null);
            failed = failure != null;
            if (failure != null) {
                error = describe(failure);
            }
        }
        return Optional.of(new DeliveryReport(List.copyOf(ids), failed, error));
    }

    private static boolean isDeliveryStatusReport(MimeMessage message) throws MessagingException {
        if (!message.isMimeType("multipart/report")) {
            return false;
        }
        try {
            String type = new ContentType(message.getContentType()).getParameter("report-type");
            return type == null || "delivery-status".equalsIgnoreCase(type);
        } catch (MessagingException e) {
            return true;
        }
    }

    private static boolean fromMailDaemon(MimeMessage message) throws MessagingException {
        Address[] from = message.getFrom();
        if (from == null || from.length == 0 || !(from[0] instanceof InternetAddress ia)
                || ia.getAddress() == null) {
            return false;
        }
        String address = ia.getAddress().toLowerCase(Locale.ROOT);
        return address.startsWith("mailer-daemon@") || address.startsWith("postmaster@");
    }

    private void walk(Part part, List<Recipient> recipients, Set<String> ids)
            throws MessagingException, IOException {
        if (part.isMimeType("message/delivery-status")
                || part.isMimeType("message/global-delivery-status")) {
            recipients.addAll(parseStatus(readText(part)));
        } else if (part.isMimeType("message/rfc822") || part.isMimeType("text/rfc822-headers")
                || part.isMimeType("message/global") || part.isMimeType("message/global-headers")) {
            try (InputStream in = part.getInputStream()) {
                InternetHeaders headers = new InternetHeaders(in);
                String id = headers.getHeader("Message-ID", null);
                addId(id, ids);
            }
        } else if (part.isMimeType("multipart/*")) {
            Object content = part.getContent();
            if (content instanceof Multipart multipart) {
                for (int i = 0; i < multipart.getCount(); i++) {
                    walk(multipart.getBodyPart(i), recipients, ids);
                }
            }
        }
    }

    private static String readText(Part part) throws MessagingException, IOException {
        try (InputStream in = part.getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /**
     * The first block is per-message fields; each later block is one
     * recipient. Folded lines (leading whitespace) continue the field before.
     */
    static List<Recipient> parseStatus(String text) {
        List<Recipient> out = new ArrayList<>();
        String[] blocks = text.replace("\r\n", "\n").split("\n\\s*\n");
        for (int b = 1; b < blocks.length; b++) {
            String address = null, action = null, status = null, diagnostic = null;
            for (String line : unfold(blocks[b])) {
                int colon = line.indexOf(':');
                if (colon < 0) continue;
                String field = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
                String value = line.substring(colon + 1).trim();
                switch (field) {
                    case "final-recipient", "original-recipient" -> {
                        if (address == null || "final-recipient".equals(field)) address = typedValue(value);
                    }
                    case "action" -> action = value;
                    case "status" -> status = value;
                    case "diagnostic-code" -> diagnostic = typedValue(value);
                    default -> { }
                }
            }
            if (action != null) {
                out.add(new Recipient(address, action, status, diagnostic));
            }
        }
        return out;
    }

    private static List<String> unfold(String block) {
        List<String> lines = new ArrayList<>();
        for (String line : block.split("\n")) {
            if (!lines.isEmpty() && !line.isEmpty() && Character.isWhitespace(line.charAt(0))) {
                lines.set(lines.size() - 1, lines.get(lines.size() - 1) + " " + line.trim());
            } else {
                lines.add(line);
            }
        }
        return lines;
    }

    /** {@code rfc822; bob@acme.com} → {@code bob@acme.com}; {@code smtp; 550 …} → {@code 550 …}. */
    private static String typedValue(String value) {
        int semicolon = value.indexOf(';');
        String v = semicolon >= 0 ? value.substring(semicolon + 1).trim() : value;
        return v.isEmpty() ? null : v.replaceAll("\\s+", " ");
    }

    private static String describe(Recipient failure) {
        String reason = failure.diagnostic() != null ? failure.diagnostic() : failure.status();
        String error;
        if (failure.address() != null && reason != null) {
            error = failure.address() + ": " + reason;
        } else if (failure.address() != null) {
            error = failure.address();
        } else {
            error = reason;
        }
        if (error == null) return null;
        return error.length() <= MAX_ERROR_LENGTH ? error : error.substring(0, MAX_ERROR_LENGTH);
    }

    private static void addHeader(MimeMessage message, String name, Set<String> ids) throws MessagingException {
        String[] values = message.getHeader(name);
        if (values != null && values.length > 0) {
            addId(values[0], ids);
        }
    }

    private static void addId(String raw, Set<String> ids) {
        if (raw == null) return;
        String id = raw.trim();
        if (!id.isEmpty()) ids.add(id);
    }
}
