package com.emailmessenger.service;

/**
 * The quote shown on a bubble that answers another message of the same
 * conversation: who sent the answered message and one line of it. Carried on
 * the answering bubble so a paged client can quote a message it has not loaded.
 */
public record ReplyPreview(Long messageId, boolean outbound, String senderLabel, String snippet) {

    static final int SNIPPET_MAX = 90;

    /** One line of {@code plainText} per API.md §5.6 {@code replyTo.snippet}. */
    static String snippet(String plainText, String firstAttachment) {
        String line = plainText == null ? "" : plainText.replaceAll("\\s+", " ").trim();
        if (line.isEmpty()) {
            return firstAttachment != null && !firstAttachment.isBlank()
                    ? "📎 " + firstAttachment : "(no text)";
        }
        return line.length() > SNIPPET_MAX ? line.substring(0, SNIPPET_MAX) + "…" : line;
    }
}
