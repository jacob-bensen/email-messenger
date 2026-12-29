package com.emailmessenger.email;

import jakarta.mail.BodyPart;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.internet.ContentType;
import jakarta.mail.internet.InternetHeaders;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.ParseException;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Recognizes RFC 3464 delivery reports ({@code multipart/report;
 * report-type=delivery-status}) and reads what the server needs from them:
 * whether a recipient failed, why, and which message bounced
 * ({@code docs/API.md} §5.6 {@code delivery}).
 */
final class DeliveryReportParser {

    static final int MAX_ERROR_LENGTH = 500;

    /**
     * @param failed            at least one recipient block says {@code Action: failed}
     * @param originalMessageId Message-ID of the bounced mail, or null when the
     *                          report names none
     * @param error             the first failed recipient's diagnostic (else its
     *                          status code), or null
     */
    record DeliveryReport(boolean failed, String originalMessageId, String error) {}

    private DeliveryReportParser() {}

    /** Empty when {@code mime} is not a delivery report at all. */
    static Optional<DeliveryReport> parse(MimeMessage mime) throws MessagingException, IOException {
        if (!isDeliveryReport(mime)) {
            return Optional.empty();
        }
        boolean failed = false;
        String error = null;
        String originalId = null;
        if (mime.getContent() instanceof Multipart parts) {
            for (int i = 0; i < parts.getCount(); i++) {
                BodyPart part = parts.getBodyPart(i);
                if (part.isMimeType("message/delivery-status")
                        || part.isMimeType("message/global-delivery-status")) {
                    for (List<String[]> block : fieldBlocks(readAll(part.getInputStream()))) {
                        if (!"failed".equals(actionOf(block))) {
                            continue;
                        }
                        if (!failed) {
                            error = errorOf(block);
                        }
                        failed = true;
                    }
                } else if (originalId == null && (part.isMimeType("message/rfc822")
                        || part.isMimeType("message/global"))) {
                    originalId = returnedMessageId(part);
                } else if (originalId == null && (part.isMimeType("text/rfc822-headers")
                        || part.isMimeType("message/global-headers"))) {
                    originalId = trimToNull(
                            new InternetHeaders(part.getInputStream()).getHeader("Message-ID", null));
                }
            }
        }
        if (originalId == null) {
            String[] inReplyTo = mime.getHeader("In-Reply-To");
            originalId = inReplyTo == null || inReplyTo.length == 0 ? null : trimToNull(inReplyTo[0]);
        }
        return Optional.of(new DeliveryReport(failed, originalId, error));
    }

    private static boolean isDeliveryReport(MimeMessage mime) throws MessagingException {
        if (!mime.isMimeType("multipart/report")) {
            return false;
        }
        try {
            String reportType = new ContentType(mime.getContentType()).getParameter("report-type");
            return reportType != null && reportType.trim().equalsIgnoreCase("delivery-status");
        } catch (ParseException e) {
            return false;
        }
    }

    private static String returnedMessageId(BodyPart part) throws MessagingException, IOException {
        Object content = part.getContent();
        if (content instanceof MimeMessage returned) {
            return trimToNull(returned.getMessageID());
        }
        // Some handlers hand back the raw stream; the headers come first.
        return trimToNull(new InternetHeaders(part.getInputStream()).getHeader("Message-ID", null));
    }

    /** RFC 3464 §2.1: header-style fields in blank-line separated groups. */
    static List<List<String[]>> fieldBlocks(String text) {
        List<List<String[]>> blocks = new ArrayList<>();
        List<String[]> current = new ArrayList<>();
        for (String line : text.split("\r?\n", -1)) {
            if (line.isBlank()) {
                if (!current.isEmpty()) {
                    blocks.add(current);
                    current = new ArrayList<>();
                }
            } else if (Character.isWhitespace(line.charAt(0)) && !current.isEmpty()) {
                String[] last = current.get(current.size() - 1);
                last[1] = last[1] + " " + line.strip();
            } else {
                int colon = line.indexOf(':');
                if (colon > 0) {
                    current.add(new String[] {
                            line.substring(0, colon).strip().toLowerCase(Locale.ROOT),
                            line.substring(colon + 1).strip()});
                }
            }
        }
        if (!current.isEmpty()) {
            blocks.add(current);
        }
        return blocks;
    }

    private static String actionOf(List<String[]> block) {
        String action = field(block, "action");
        // The value may carry an RFC 822 comment: "failed (bad mailbox)".
        return action == null ? null : action.split("[\\s(]", 2)[0].toLowerCase(Locale.ROOT);
    }

    private static String errorOf(List<String[]> block) {
        String diagnostic = field(block, "diagnostic-code");
        if (diagnostic != null) {
            // "smtp; 550 5.1.1 ..." — drop the diagnostic-type prefix.
            int semicolon = diagnostic.indexOf(';');
            diagnostic = trimToNull(semicolon >= 0 ? diagnostic.substring(semicolon + 1) : diagnostic);
        }
        String error = diagnostic != null ? diagnostic : trimToNull(field(block, "status"));
        if (error != null && error.length() > MAX_ERROR_LENGTH) {
            error = error.substring(0, MAX_ERROR_LENGTH);
        }
        return error;
    }

    private static String field(List<String[]> block, String name) {
        for (String[] f : block) {
            if (f[0].equals(name)) {
                return f[1];
            }
        }
        return null;
    }

    private static String readAll(InputStream in) throws IOException {
        try (in) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String trimToNull(String s) {
        if (s == null) {
            return null;
        }
        String t = s.strip();
        return t.isEmpty() ? null : t;
    }
}
