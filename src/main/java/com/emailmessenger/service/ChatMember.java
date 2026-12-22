package com.emailmessenger.service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * One non-owner participant in a conversation, for the chat header and the
 * signature panel. {@code renamed} says the display name is the owner's own
 * for them, {@code mailName} is the one read from mail (or null). {@code nameFromSignature} says the display name was read
 * from their signature because no mail named them. {@code signatureHtml} is that person's most recent
 * signature (pre-sanitized), or "" if none was detected; {@code card} is
 * that signature read into contact fields, or null with no signature;
 * {@code signatureSentAt} when the message it came from was sent and
 * {@code signatureElsewhere} whether that message is outside this conversation
 * (docs/API.md §5.6); {@code pastDetails} the contact details their signatures
 * replaced, newest first.
 */
public record ChatMember(
    String email,
    String displayName,
    boolean renamed,
    String mailName,
    boolean nameFromSignature,
    String initials,
    String label,
    String signatureHtml,
    SignatureCard card,
    LocalDateTime signatureSentAt,
    boolean signatureElsewhere,
    List<SignatureHistory.PastDetail> pastDetails
) {
    public boolean hasSignature() {
        return signatureHtml != null && !signatureHtml.isBlank();
    }
}
