package com.emailmessenger.email;

import jakarta.mail.Address;
import jakarta.mail.BodyPart;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.ContentType;
import jakarta.mail.internet.InternetAddress;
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
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Recognizes delivery reports and reads what the server needs from them:
 * whether a recipient failed, why, and which message bounced
 * ({@code docs/API.md} §5.6 {@code delivery}). RFC 3464 reports
 * ({@code multipart/report; report-type=delivery-status}) are read from
 * their machine-readable part; older servers' plain-text bounces are
 * recognized by sender and subject ({@link #plainTextBounce}).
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
            return parsePlainText(mime);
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

    /**
     * A bounce without a {@code message/delivery-status} part (qmail's
     * "failure notice", older Exchange and Sendmail): the human-readable text,
     * plus a returned message or headers part when there is one.
     */
    private static Optional<DeliveryReport> parsePlainText(MimeMessage mime)
            throws MessagingException, IOException {
        String from = firstAddress(mime);
        String subject = mime.getSubject();
        if (!looksLikeBounce(from, subject)) {
            return Optional.empty();
        }
        StringBuilder text = new StringBuilder();
        String returnedId = null;
        Object content = mime.getContent();
        if (content instanceof String s && mime.isMimeType("text/plain")) {
            text.append(s);
        } else if (content instanceof Multipart parts) {
            for (int i = 0; i < parts.getCount(); i++) {
                BodyPart part = parts.getBodyPart(i);
                if (part.isMimeType("text/plain") && part.getContent() instanceof String s) {
                    text.append(s).append('\n');
                } else if (returnedId == null && (part.isMimeType("message/rfc822")
                        || part.isMimeType("message/global"))) {
                    returnedId = returnedMessageId(part);
                } else if (returnedId == null && (part.isMimeType("text/rfc822-headers")
                        || part.isMimeType("message/global-headers"))) {
                    returnedId = trimToNull(
                            new InternetHeaders(part.getInputStream()).getHeader("Message-ID", null));
                }
            }
        }
        String[] inReplyTo = mime.getHeader("In-Reply-To");
        String[] references = mime.getHeader("References");
        String referenced = inReplyTo != null && inReplyTo.length > 0
                ? inReplyTo[0]
                : references != null && references.length > 0 ? lastId(references[0]) : null;
        return plainTextBounce(from, subject, text.toString(),
                returnedId != null ? returnedId : referenced);
    }

    /**
     * The plain-text bounce rule, shared by import and the cleanup of bounces
     * stored before it existed ({@code BounceCleanup}). A bounce comes from a
     * {@code MAILER-DAEMON} or {@code postmaster} address and has a bounce
     * subject; delay warnings are reports that failed nothing. The original
     * is {@code referencedId} when known, else the first {@code Message-ID:}
     * line quoted in the text (the returned headers); the error is the first
     * line carrying an SMTP reply or enhanced status code.
     */
    static Optional<DeliveryReport> plainTextBounce(String fromAddress, String subject, String text,
                                                    String referencedId) {
        if (!looksLikeBounce(fromAddress, subject)) {
            return Optional.empty();
        }
        String lowerSubject = subject.toLowerCase(Locale.ROOT);
        if (DELAY.matcher(lowerSubject).find()) {
            return Optional.of(new DeliveryReport(false, null, null));
        }
        String body = text == null ? "" : text;
        String originalId = trimToNull(referencedId);
        if (originalId == null) {
            Matcher m = QUOTED_MESSAGE_ID.matcher(body);
            originalId = m.find() ? m.group(1) : null;
        }
        String error = null;
        for (String line : body.split("\r?\n")) {
            String stripped = line.strip();
            if (stripped.regionMatches(true, 0, "Message-ID:", 0, 11)) {
                continue;
            }
            if (SMTP_CODE.matcher(stripped).find()) {
                error = stripped.length() > MAX_ERROR_LENGTH
                        ? stripped.substring(0, MAX_ERROR_LENGTH) : stripped;
                break;
            }
        }
        return Optional.of(new DeliveryReport(true, originalId, error));
    }

    static boolean looksLikeBounce(String fromAddress, String subject) {
        if (fromAddress == null || subject == null) {
            return false;
        }
        String address = fromAddress.strip().toLowerCase(Locale.ROOT);
        int at = address.indexOf('@');
        String local = at >= 0 ? address.substring(0, at) : address;
        if (!BOUNCE_SENDERS.contains(local)) {
            return false;
        }
        String lower = subject.toLowerCase(Locale.ROOT);
        return BOUNCE_SUBJECT.matcher(lower).find() || DELAY.matcher(lower).find();
    }

    private static final Set<String> BOUNCE_SENDERS =
            Set.of("mailer-daemon", "postmaster", "mail-daemon", "mailerdaemon");

    // Postfix, Gmail, Exim, qmail, Sendmail and Exchange subjects, lowercased.
    private static final Pattern BOUNCE_SUBJECT = Pattern.compile(
            "undeliver|undelivered mail|delivery status notification|delivery fail"
                    + "|failure notice|returned mail|mail delivery failed|could not be delivered"
                    + "|non-?deliver|delivery has failed|mail delivery system");

    private static final Pattern DELAY = Pattern.compile("\\bdelay|delivery warning|\\bwarning:");

    private static final Pattern QUOTED_MESSAGE_ID =
            Pattern.compile("(?im)^\\s*Message-ID:\\s*(<[^>\\s]+>)");

    // "550 5.1.1", "550-5.1.1", "#5.1.1", or a bare "550 " reply after "said:".
    private static final Pattern SMTP_CODE = Pattern.compile(
            "\\b[45]\\d\\d[ -][245]\\.\\d{1,3}\\.\\d{1,3}\\b|#[45]\\.\\d{1,3}\\.\\d{1,3}\\b"
                    + "|said:\\s*[45]\\d\\d\\b|\\b[45]\\d\\d\\s+[A-Za-z]");

    private static String firstAddress(MimeMessage mime) throws MessagingException {
        try {
            Address[] from = mime.getFrom();
            if (from != null && from.length > 0 && from[0] instanceof InternetAddress a) {
                return a.getAddress();
            }
        } catch (AddressException e) {
            return null;
        }
        return null;
    }

    private static String lastId(String references) {
        String[] ids = references.trim().split("\\s+");
        return ids.length == 0 ? null : trimToNull(ids[ids.length - 1]);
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
