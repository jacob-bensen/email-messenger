package com.emailmessenger.service;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Finds where a sender's signature details changed over a conversation
 * (docs/API.md §5.6 {@code signatureChanges}). Each field is compared with the
 * last value that sender's signatures had for it, so a short signature that
 * leaves a field out is not a change; only a different non-empty value is.
 * A sender's first signature is the baseline and never a change.
 */
final class SignatureHistory {

    /** One inbound message with a signature card, in timeline order. */
    record Entry(Long messageId, String senderEmail, SignatureCard card) {}

    private record Value(String key, String shown) {}

    private SignatureHistory() {}

    static Map<Long, List<SignatureChange>> changes(List<Entry> entries) {
        Map<String, Map<SignatureChange.Field, Value>> known = new HashMap<>();
        Map<Long, List<SignatureChange>> out = new HashMap<>();
        for (Entry entry : entries) {
            if (entry.card() == null || entry.senderEmail() == null) {
                continue;
            }
            String sender = entry.senderEmail().trim().toLowerCase(Locale.ROOT);
            Map<SignatureChange.Field, Value> last =
                    known.computeIfAbsent(sender, k -> new EnumMap<>(SignatureChange.Field.class));
            List<SignatureChange> found = new ArrayList<>();
            for (SignatureChange.Field field : SignatureChange.Field.values()) {
                Value now = valueOf(entry.card(), field);
                if (now == null) {
                    continue;
                }
                Value before = last.put(field, now);
                if (before != null && !before.key().equals(now.key())) {
                    found.add(new SignatureChange(field, before.shown(), now.shown()));
                }
            }
            if (!found.isEmpty() && entry.messageId() != null) {
                out.put(entry.messageId(), List.copyOf(found));
            }
        }
        return out;
    }

    private static Value valueOf(SignatureCard card, SignatureChange.Field field) {
        return switch (field) {
            case TITLE -> text(card.title());
            case COMPANY -> text(card.company());
            case PHONE -> list(card.phones().stream().map(SignatureCard.Phone::tel).toList(),
                    card.phones().stream().map(SignatureCard.Phone::number).toList());
            case SITE -> list(card.sites().stream().map(SignatureHistory::siteKey).toList(), card.sites());
        };
    }

    private static Value text(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String shown = value.trim().replaceAll("\\s+", " ");
        return new Value(shown.toLowerCase(Locale.ROOT), shown);
    }

    private static Value list(List<String> keys, List<String> shown) {
        if (keys.isEmpty()) {
            return null;
        }
        // Order-insensitive: reordering the same numbers is not a change.
        Set<String> sorted = keys.stream().sorted().collect(Collectors.toCollection(LinkedHashSet::new));
        return new Value(String.join("\n", sorted), String.join(", ", shown));
    }

    private static String siteKey(String url) {
        String key = url.toLowerCase(Locale.ROOT).replaceFirst("^https?://", "").replaceFirst("^www\\.", "");
        return key.endsWith("/") ? key.substring(0, key.length() - 1) : key;
    }
}
