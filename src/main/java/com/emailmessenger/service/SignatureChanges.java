package com.emailmessenger.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Compares two contact cards of the same sender into timeline notes
 * (docs/API.md §5.6 "Signature changes"). Disappearing values are mostly
 * not reported: a short sign-off on a quick reply routinely drops the title
 * or a number, and "removed" notes for those would be noise.
 */
public final class SignatureChanges {

    static final int MAX_CHANGES = 6;

    private SignatureChanges() {}

    /** The notes for {@code after} given the sender's previous card with details; empty if none. */
    public static List<SignatureChange> between(SignatureCard before, SignatureCard after) {
        if (before == null || after == null || !before.hasDetails() || !after.hasDetails()) {
            return List.of();
        }
        List<SignatureChange> out = new ArrayList<>();
        text(out, "title", "Title", before.title(), after.title());
        text(out, "company", "Company", before.company(), after.company());
        phones(out, before.phones(), after.phones());
        sites(out, before.sites(), after.sites());
        return out.size() > MAX_CHANGES ? List.copyOf(out.subList(0, MAX_CHANGES)) : List.copyOf(out);
    }

    private static void text(List<SignatureChange> out, String field, String name, String from, String to) {
        if (to == null || comparable(to).equals(from == null ? null : comparable(from))) {
            return;
        }
        out.add(from == null
                ? new SignatureChange(field, null, to, name + " added: " + to)
                : new SignatureChange(field, from, to, name + " changed: " + from + " → " + to));
    }

    private static void phones(List<SignatureChange> out, List<SignatureCard.Phone> before,
                               List<SignatureCard.Phone> after) {
        Map<String, SignatureCard.Phone> removed = byTel(before);
        List<SignatureCard.Phone> added = new ArrayList<>();
        for (SignatureCard.Phone p : after) {
            if (removed.remove(p.tel()) == null) {
                added.add(p);
            }
        }
        for (SignatureCard.Phone p : added) {
            SignatureCard.Phone old = removed.values().stream()
                    .filter(r -> Objects.equals(lower(r.label()), lower(p.label())))
                    .findFirst().orElse(null);
            String name = phoneName(p.label());
            if (old != null) {
                removed.remove(old.tel());
                out.add(new SignatureChange("phone", old.number(), p.number(),
                        name + " changed: " + old.number() + " → " + p.number()));
            } else {
                out.add(new SignatureChange("phone", null, p.number(), name + " added: " + p.number()));
            }
        }
        if (!after.isEmpty()) {
            for (SignatureCard.Phone p : removed.values()) {
                out.add(new SignatureChange("phone", p.number(), null,
                        phoneName(p.label()) + " removed: " + p.number()));
            }
        }
    }

    private static void sites(List<SignatureChange> out, List<String> before, List<String> after) {
        Map<String, String> removed = new LinkedHashMap<>();
        for (String s : before) {
            removed.put(siteKey(s), s);
        }
        for (String s : after) {
            if (removed.remove(siteKey(s)) == null) {
                out.add(new SignatureChange("site", null, s, "Website added: " + s));
            }
        }
        if (!after.isEmpty()) {
            for (String s : removed.values()) {
                out.add(new SignatureChange("site", s, null, "Website removed: " + s));
            }
        }
    }

    private static Map<String, SignatureCard.Phone> byTel(List<SignatureCard.Phone> phones) {
        Map<String, SignatureCard.Phone> map = new LinkedHashMap<>();
        for (SignatureCard.Phone p : phones) {
            map.putIfAbsent(p.tel(), p);
        }
        return map;
    }

    private static String phoneName(String label) {
        return (label == null ? "Phone" : label) + " number";
    }

    private static String siteKey(String url) {
        return url.toLowerCase(Locale.ROOT).replaceFirst("^https?://", "").replaceFirst("^www\\.", "")
                .replaceFirst("/+$", "");
    }

    private static String lower(String s) {
        return s == null ? null : s.toLowerCase(Locale.ROOT);
    }

    private static String comparable(String s) {
        return s.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }
}
