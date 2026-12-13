package com.emailmessenger.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Compares two consecutive signature cards from one sender (docs/API.md §5.6
 * {@code signatureChanges}). Only a value replaced by a different value counts:
 * quick replies often carry a shortened signature, so a field appearing or
 * disappearing is parse noise rather than news.
 */
public final class SignatureChanges {

    private SignatureChanges() {}

    public static List<SignatureChange> between(SignatureCard previous, SignatureCard current) {
        if (previous == null || current == null) {
            return List.of();
        }
        List<SignatureChange> changes = new ArrayList<>();
        text(SignatureChange.TITLE, previous.title(), current.title(), changes);
        text(SignatureChange.COMPANY, previous.company(), current.company(), changes);
        if (!previous.phones().isEmpty() && !current.phones().isEmpty()
                && !tels(previous).equals(tels(current))) {
            changes.add(new SignatureChange(SignatureChange.PHONE, numbers(previous), numbers(current)));
        }
        return List.copyOf(changes);
    }

    private static void text(String field, String from, String to, List<SignatureChange> out) {
        if (isBlank(from) || isBlank(to) || normalize(from).equals(normalize(to))) {
            return;
        }
        out.add(new SignatureChange(field, from.strip(), to.strip()));
    }

    private static Set<String> tels(SignatureCard card) {
        return card.phones().stream().map(SignatureCard.Phone::tel).collect(Collectors.toSet());
    }

    private static String numbers(SignatureCard card) {
        return card.phones().stream().map(SignatureCard.Phone::number).distinct()
                .collect(Collectors.joining(", "));
    }

    private static String normalize(String value) {
        return value.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
