package com.emailmessenger.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Tracks each sender's signature card through a conversation, oldest message
 * first, and reports the fields a new card changes (docs/API.md §5.6
 * {@code signatureChanges}). A field is compared only against the last card
 * that showed it, and a card without the field changes nothing: senders often
 * alternate a full signature with a short reply one, and that must not read as
 * their title or phone number disappearing and coming back.
 */
final class SignatureChanges {

    private final Map<String, Kept> bySender = new HashMap<>();

    private static final class Kept {
        String title;
        String company;
        Set<String> tels;
        String numbers;
    }

    /** The changes {@code card} brings for {@code senderEmail}, then remembers it. */
    List<SignatureChange> next(String senderEmail, SignatureCard card) {
        Kept kept = bySender.computeIfAbsent(senderEmail.trim().toLowerCase(Locale.ROOT), k -> new Kept());
        List<SignatureChange> changes = new ArrayList<>(3);

        if (card.title() != null) {
            if (kept.title != null && differs(kept.title, card.title())) {
                changes.add(new SignatureChange(SignatureChange.Field.TITLE, kept.title, card.title()));
            }
            kept.title = card.title();
        }
        if (card.company() != null) {
            if (kept.company != null && differs(kept.company, card.company())) {
                changes.add(new SignatureChange(SignatureChange.Field.COMPANY, kept.company, card.company()));
            }
            kept.company = card.company();
        }
        if (!card.phones().isEmpty()) {
            Set<String> tels = card.phones().stream().map(SignatureCard.Phone::tel)
                    .collect(Collectors.toCollection(LinkedHashSet::new));
            String numbers = card.phones().stream().map(SignatureCard.Phone::number)
                    .collect(Collectors.joining(", "));
            if (kept.tels != null && !kept.tels.equals(tels)) {
                changes.add(new SignatureChange(SignatureChange.Field.PHONES, kept.numbers, numbers));
            }
            kept.tels = tels;
            kept.numbers = numbers;
        }
        return changes;
    }

    // Case and spacing differences are formatting, not a new title.
    private static boolean differs(String a, String b) {
        return !Objects.equals(squash(a), squash(b));
    }

    private static String squash(String s) {
        return s.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }
}
