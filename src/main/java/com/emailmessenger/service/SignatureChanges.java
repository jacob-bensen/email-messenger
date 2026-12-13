package com.emailmessenger.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Compares two signature cards of the same sender. Only replacements count:
 * a field present on both cards with a different value. A field that appears
 * or disappears is ignored, because quick replies often carry a shorter
 * signature than the full one and would otherwise flap on every message.
 */
final class SignatureChanges {

    private SignatureChanges() {}

    static List<SignatureChange> between(SignatureCard previous, SignatureCard current) {
        if (previous == null || current == null) {
            return List.of();
        }
        List<SignatureChange> changes = new ArrayList<>();
        text(changes, SignatureChange.Field.TITLE, previous.title(), current.title());
        text(changes, SignatureChange.Field.COMPANY, previous.company(), current.company());
        Map<String, SignatureCard.Phone> before = singleByLabel(previous.phones());
        Map<String, SignatureCard.Phone> after = singleByLabel(current.phones());
        for (Map.Entry<String, SignatureCard.Phone> entry : after.entrySet()) {
            SignatureCard.Phone old = before.get(entry.getKey());
            SignatureCard.Phone now = entry.getValue();
            if (old != null && !Objects.equals(old.tel(), now.tel())) {
                changes.add(new SignatureChange(SignatureChange.Field.PHONE, now.label(),
                        old.number(), now.number()));
            }
        }
        return List.copyOf(changes);
    }

    private static void text(List<SignatureChange> out, SignatureChange.Field field,
                             String previous, String current) {
        if (previous != null && current != null && !previous.equalsIgnoreCase(current)) {
            out.add(new SignatureChange(field, null, previous, current));
        }
    }

    /** Label (lower-cased, "" for none) → phone, keeping only labels used once on the card. */
    private static Map<String, SignatureCard.Phone> singleByLabel(List<SignatureCard.Phone> phones) {
        Map<String, SignatureCard.Phone> byLabel = new LinkedHashMap<>();
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (SignatureCard.Phone phone : phones) {
            String key = phone.label() == null ? "" : phone.label().toLowerCase(Locale.ROOT);
            counts.merge(key, 1, Integer::sum);
            byLabel.putIfAbsent(key, phone);
        }
        byLabel.keySet().removeIf(key -> counts.get(key) > 1);
        return byLabel;
    }
}
