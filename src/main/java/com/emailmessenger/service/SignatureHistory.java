package com.emailmessenger.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * What one sender's signatures have said so far, in timeline order
 * (docs/API.md §5.6 {@code signatureChanges}). Each field keeps its last known
 * value, so a signature that omits it changes nothing; only replacing a known
 * value counts.
 */
final class SignatureHistory {

    private String title;
    private String company;
    // Phone label key ("" for unlabelled) → last known phone under that label.
    private final Map<String, SignatureCard.Phone> phones = new HashMap<>();

    /** Records {@code card} and returns what it replaced, in title, company, phones order. */
    List<SignatureChange> observe(SignatureCard card) {
        List<SignatureChange> changes = new ArrayList<>();
        if (replaces(title, card.title())) {
            changes.add(new SignatureChange(SignatureChange.Field.TITLE, null, title, card.title()));
        }
        if (replaces(company, card.company())) {
            changes.add(new SignatureChange(SignatureChange.Field.COMPANY, null, company, card.company()));
        }
        // A respelling of the known value keeps the known spelling for "from".
        if (title == null || replaces(title, card.title())) {
            title = card.title();
        }
        if (company == null || replaces(company, card.company())) {
            company = card.company();
        }
        for (Map.Entry<String, SignatureCard.Phone> entry : uniquelyLabelled(card.phones()).entrySet()) {
            SignatureCard.Phone known = phones.get(entry.getKey());
            SignatureCard.Phone now = entry.getValue();
            if (known != null && !known.tel().equals(now.tel())) {
                changes.add(new SignatureChange(SignatureChange.Field.PHONE, now.label(),
                        known.number(), now.number()));
            }
            phones.put(entry.getKey(), now);
        }
        return changes;
    }

    private static boolean replaces(String known, String now) {
        return known != null && now != null
                && !known.strip().equalsIgnoreCase(now.strip());
    }

    /** Phones keyed by label, dropping labels that occur twice (no way to pair them). */
    private static Map<String, SignatureCard.Phone> uniquelyLabelled(List<SignatureCard.Phone> phones) {
        Map<String, SignatureCard.Phone> byLabel = new LinkedHashMap<>();
        Set<String> repeated = new HashSet<>();
        for (SignatureCard.Phone phone : phones) {
            String key = phone.label() == null ? "" : phone.label().strip().toLowerCase(Locale.ROOT);
            if (byLabel.putIfAbsent(key, phone) != null) {
                repeated.add(key);
            }
        }
        byLabel.keySet().removeAll(repeated);
        return byLabel;
    }
}
