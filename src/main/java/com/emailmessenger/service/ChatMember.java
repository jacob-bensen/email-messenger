package com.emailmessenger.service;

/**
 * One non-owner participant in a conversation, for the chat header and the
 * signature panel. {@code signatureHtml} is that person's most recent
 * signature (pre-sanitized), or "" if none was detected; {@code card} is the
 * same signature read as a contact card, or null without one.
 */
public record ChatMember(
    String email,
    String displayName,
    String initials,
    String label,
    String signatureHtml,
    SignatureCard card
) {
    public boolean hasSignature() {
        return signatureHtml != null && !signatureHtml.isBlank();
    }

    public boolean hasContactDetails() {
        return card != null && (!card.phones().isEmpty() || !card.links().isEmpty());
    }
}
