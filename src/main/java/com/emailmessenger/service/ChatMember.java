package com.emailmessenger.service;

/**
 * One non-owner participant in a conversation, for the chat header and the
 * signature panel. {@code signatureHtml} is that person's most recent
 * signature (pre-sanitized), or "" if none was detected; {@code contact} is
 * the card parsed from it, or null without a signature.
 */
public record ChatMember(
    String email,
    String displayName,
    String initials,
    String label,
    String signatureHtml,
    ContactCard contact
) {
    public boolean hasSignature() {
        return signatureHtml != null && !signatureHtml.isBlank();
    }
}
