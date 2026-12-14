package com.emailmessenger.service;

import java.util.List;

/**
 * One non-owner participant in a conversation, for the chat header and the
 * signature panel. {@code signatureHtml} is that person's most recent
 * signature (pre-sanitized), or "" if none was detected; {@code card} is
 * that signature read into contact fields, or null with no signature;
 * {@code previous} the details their earlier signatures in the conversation
 * showed and later replaced (empty without a card).
 */
public record ChatMember(
    String email,
    String displayName,
    String initials,
    String label,
    String signatureHtml,
    SignatureCard card,
    List<SignatureHistory.Past> previous
) {
    public boolean hasSignature() {
        return signatureHtml != null && !signatureHtml.isBlank();
    }
}
