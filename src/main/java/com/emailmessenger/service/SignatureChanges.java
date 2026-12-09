package com.emailmessenger.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Compares a sender's signature card with their previous one (docs/API.md
 * §5.6 "Signature changes").
 */
final class SignatureChanges {

    private SignatureChanges() {}

    /**
     * What changed from {@code before} to {@code after}, or an empty list when
     * nothing did or when the only differences are removals — a shortened
     * sign-off (a reply from a phone) is not news, and the caller keeps the
     * fuller card as the baseline.
     */
    static List<SignatureChange> diff(SignatureCard before, SignatureCard after) {
        List<SignatureChange> changes = new ArrayList<>();
        text(changes, SignatureChange.Field.TITLE, before.title(), after.title());
        text(changes, SignatureChange.Field.COMPANY, before.company(), after.company());
        phones(changes, before.phones(), after.phones());
        sites(changes, before.sites(), after.sites());
        boolean news = changes.stream().anyMatch(c -> c.kind() != SignatureChange.Kind.REMOVED);
        return news ? List.copyOf(changes) : List.of();
    }

    private static void text(List<SignatureChange> out, SignatureChange.Field field, String before, String after) {
        String b = blankToNull(before);
        String a = blankToNull(after);
        if (b == null && a == null) {
            return;
        }
        if (b == null) {
            out.add(new SignatureChange(field, SignatureChange.Kind.ADDED, null, null, a));
        } else if (a == null) {
            out.add(new SignatureChange(field, SignatureChange.Kind.REMOVED, null, b, null));
        } else if (!b.equalsIgnoreCase(a)) {
            out.add(new SignatureChange(field, SignatureChange.Kind.CHANGED, null, b, a));
        }
    }

    private static void phones(List<SignatureChange> out, List<SignatureCard.Phone> before,
                               List<SignatureCard.Phone> after) {
        Map<String, SignatureCard.Phone> gone = new LinkedHashMap<>();
        for (SignatureCard.Phone p : before) {
            gone.put(p.tel(), p);
        }
        List<SignatureCard.Phone> fresh = new ArrayList<>();
        for (SignatureCard.Phone p : after) {
            if (gone.remove(p.tel()) == null) {
                fresh.add(p);
            }
        }
        for (SignatureCard.Phone p : fresh) {
            SignatureCard.Phone replaced = p.label() == null ? null : gone.values().stream()
                    .filter(old -> p.label().equalsIgnoreCase(old.label()))
                    .findFirst().orElse(null);
            if (replaced != null) {
                gone.remove(replaced.tel());
                out.add(new SignatureChange(SignatureChange.Field.PHONE, SignatureChange.Kind.CHANGED,
                        p.label(), replaced.number(), p.number()));
            } else {
                out.add(new SignatureChange(SignatureChange.Field.PHONE, SignatureChange.Kind.ADDED,
                        p.label(), null, p.number()));
            }
        }
        for (SignatureCard.Phone p : gone.values()) {
            out.add(new SignatureChange(SignatureChange.Field.PHONE, SignatureChange.Kind.REMOVED,
                    p.label(), p.number(), null));
        }
    }

    private static void sites(List<SignatureChange> out, List<String> before, List<String> after) {
        Map<String, String> gone = new LinkedHashMap<>();
        for (String s : before) {
            gone.put(siteKey(s), s);
        }
        for (String s : after) {
            if (gone.remove(siteKey(s)) == null) {
                out.add(new SignatureChange(SignatureChange.Field.SITE, SignatureChange.Kind.ADDED, null, null, s));
            }
        }
        for (String s : gone.values()) {
            out.add(new SignatureChange(SignatureChange.Field.SITE, SignatureChange.Kind.REMOVED, null, s, null));
        }
    }

    private static String siteKey(String url) {
        String key = url.toLowerCase(Locale.ROOT);
        return key.endsWith("/") ? key.substring(0, key.length() - 1) : key;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    /** Tracks each sender's baseline card while walking a timeline. */
    static final class Walker {
        private final Map<String, SignatureCard> baselines = new LinkedHashMap<>();

        /** The changes {@code card} brings for {@code senderEmail}; updates the baseline. */
        List<SignatureChange> next(String senderEmail, SignatureCard card) {
            if (card == null || !card.hasDetails()) {
                return List.of();
            }
            String key = Objects.requireNonNull(senderEmail).trim().toLowerCase(Locale.ROOT);
            SignatureCard baseline = baselines.get(key);
            if (baseline == null) {
                baselines.put(key, card);
                return List.of();
            }
            List<SignatureChange> changes = diff(baseline, card);
            if (!changes.isEmpty()) {
                baselines.put(key, card);
            }
            return changes;
        }
    }
}
