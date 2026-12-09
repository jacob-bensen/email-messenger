package com.emailmessenger.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Turns each sender's signature cards, oldest first, into the changes a
 * timeline notes (docs/API.md §5.6 {@code signatureChanges}). Remembers the
 * last known value per field rather than the previous card, so a short
 * mobile sign-off between two full signatures reads as no change.
 */
final class SignatureHistory {

    private final Map<String, Known> bySender = new HashMap<>();

    /** Feeds the next card from {@code senderEmail}; returns what it changed. */
    List<SignatureChange> next(String senderEmail, SignatureCard card) {
        if (card == null) {
            return List.of();
        }
        Known known = bySender.computeIfAbsent(senderEmail.toLowerCase(Locale.ROOT), k -> new Known());
        List<SignatureChange> changes = new ArrayList<>(2);

        if (differs(known.title, card.title())) {
            changes.add(new SignatureChange(SignatureChange.TITLE, known.title, card.title().strip()));
        }
        if (card.title() != null) {
            known.title = card.title().strip();
        }
        if (differs(known.company, card.company())) {
            changes.add(new SignatureChange(SignatureChange.COMPANY, known.company, card.company().strip()));
        }
        if (card.company() != null) {
            known.company = card.company().strip();
        }

        if (!card.phones().isEmpty()) {
            List<String> added = card.phones().stream()
                    .filter(p -> !known.tels.contains(p.tel()))
                    .map(SignatureCard.Phone::number)
                    .toList();
            if (!added.isEmpty() && known.lastPhones != null) {
                changes.add(new SignatureChange(SignatureChange.PHONE,
                        known.lastPhones, String.join(", ", added)));
            }
            card.phones().forEach(p -> known.tels.add(p.tel()));
            known.lastPhones = String.join(", ", card.phones().stream().map(SignatureCard.Phone::number).toList());
        }
        return changes;
    }

    private static boolean differs(String known, String current) {
        return known != null && current != null && !current.isBlank()
                && !known.equalsIgnoreCase(current.strip());
    }

    private static final class Known {
        String title;
        String company;
        String lastPhones;
        final Set<String> tels = new HashSet<>();
    }
}
