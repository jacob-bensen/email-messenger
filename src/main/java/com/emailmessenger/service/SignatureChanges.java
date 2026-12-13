package com.emailmessenger.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Follows one sender's signature cards in timeline order and reports what
 * each new card changes. Each field is compared with the last value any
 * earlier card had for it, not just the previous card: replies often carry a
 * short signature (or the parser misses a line), and a field that is merely
 * absent is not treated as removed. Sites are not tracked — they churn with
 * campaign links and banners.
 */
final class SignatureChanges {

    private String title;
    private String company;
    private Map<String, SignatureCard.Phone> phones = Map.of();

    /** The changes {@code card} makes against everything seen so far; then remembers it. */
    List<SignatureChange> next(SignatureCard card) {
        List<SignatureChange> changes = new ArrayList<>();
        if (card.title() != null) {
            if (title != null && differs(title, card.title())) {
                changes.add(new SignatureChange(SignatureChange.Field.TITLE, title, card.title()));
            }
            title = card.title();
        }
        if (card.company() != null) {
            if (company != null && differs(company, card.company())) {
                changes.add(new SignatureChange(SignatureChange.Field.COMPANY, company, card.company()));
            }
            company = card.company();
        }
        if (!card.phones().isEmpty()) {
            Map<String, SignatureCard.Phone> current = new LinkedHashMap<>();
            card.phones().forEach(p -> current.put(p.tel(), p));
            if (!phones.isEmpty()) {
                changes.addAll(phoneChanges(phones, current));
            }
            phones = current;
        }
        return changes;
    }

    /**
     * New numbers paired in order with numbers no longer listed: a pair is a
     * change, a new number left over is an addition. A number left over on
     * the old side is dropped silently, like any other missing field.
     */
    private static List<SignatureChange> phoneChanges(Map<String, SignatureCard.Phone> before,
                                                      Map<String, SignatureCard.Phone> after) {
        List<SignatureCard.Phone> removed = before.values().stream()
                .filter(p -> !after.containsKey(p.tel())).toList();
        List<SignatureCard.Phone> added = after.values().stream()
                .filter(p -> !before.containsKey(p.tel())).toList();
        List<SignatureChange> changes = new ArrayList<>();
        for (int i = 0; i < added.size(); i++) {
            String was = i < removed.size() ? removed.get(i).number() : null;
            changes.add(new SignatureChange(SignatureChange.Field.PHONE, was, added.get(i).number()));
        }
        return changes;
    }

    private static boolean differs(String a, String b) {
        return !Objects.equals(squash(a), squash(b));
    }

    private static String squash(String s) {
        return s.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }
}
