package com.emailmessenger.service;

/**
 * One non-owner participant in a conversation, for the chat header and the
 * signature panel. {@code signatureHtml} is that person's most recent
 * signature (pre-sanitized), or "" if none was detected; {@code contactCard}
 * is what {@link SignatureParser} recognised in it.
 */
public record ChatMember(
    String email,
    String displayName,
    String initials,
    String label,
    String signatureHtml,
    ContactCard contactCard
) {
    public boolean hasSignature() {
        return signatureHtml != null && !signatureHtml.isBlank();
    }

    public boolean hasContactCard() {
        return contactCard != null && !contactCard.isEmpty();
    }
}
