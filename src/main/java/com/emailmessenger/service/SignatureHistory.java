package com.emailmessenger.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Finds the messages whose signature replaced a contact detail the same
 * sender's earlier signatures showed (docs/API.md §5.6 {@code
 * signatureChanges}). Only replacements are reported: a field missing from a
 * signature, or a phone/site only added or only dropped, is not a change,
 * because people alternate between a full and a short sign-off.
 */
public final class SignatureHistory {

    /** One inbound message's signature card, in timeline order. */
    public record Entry(Long messageId, String senderEmail, SignatureCard card) {}

    private SignatureHistory() {}

    /** A contact detail a sender's signature showed before replacing it (docs/API.md §5.6 {@code previous}). */
    public record Past(String field, String value) {

        public String fieldLabel() {
            return new SignatureChange(field, value, value).fieldLabel();
        }
    }

    /**
     * {@code byMessage}: message id → its changes, only for messages that have
     * any. {@code bySender}: lower-cased sender email → all their changes in
     * timeline order.
     */
    public record Changes(Map<Long, List<SignatureChange>> byMessage,
                          Map<String, List<SignatureChange>> bySender) {

        public List<SignatureChange> forSender(String email) {
            return email == null ? List.of() : bySender.getOrDefault(email.toLowerCase(Locale.ROOT), List.of());
        }
    }

    static final int MAX_PREVIOUS = 10;

    /** Message id → its changes, only for messages that have any. */
    public static Map<Long, List<SignatureChange>> changes(List<Entry> timeline) {
        return analyze(timeline).byMessage();
    }

    public static Changes analyze(List<Entry> timeline) {
        Map<String, Known> known = new HashMap<>();
        Map<Long, List<SignatureChange>> byMessage = new HashMap<>();
        Map<String, List<SignatureChange>> bySender = new HashMap<>();
        for (Entry entry : timeline) {
            if (entry.card() == null || entry.senderEmail() == null || entry.messageId() == null) {
                continue;
            }
            String sender = entry.senderEmail().toLowerCase(Locale.ROOT);
            Known last = known.computeIfAbsent(sender, k -> new Known());
            List<SignatureChange> changes = last.update(entry.card());
            if (!changes.isEmpty()) {
                byMessage.put(entry.messageId(), List.copyOf(changes));
                bySender.computeIfAbsent(sender, k -> new ArrayList<>()).addAll(changes);
            }
        }
        bySender.replaceAll((k, v) -> List.copyOf(v));
        return new Changes(byMessage, bySender);
    }

    /**
     * The values a sender's changes replaced, most recently replaced first,
     * de-duplicated with the change comparison, without any value {@code
     * current} (their latest card) still shows; at most {@link #MAX_PREVIOUS}.
     */
    public static List<Past> previous(List<SignatureChange> senderChanges, SignatureCard current) {
        Set<String> seen = new HashSet<>();
        if (current != null) {
            seen.add(compareKey(SignatureChange.TITLE, current.title()));
            seen.add(compareKey(SignatureChange.COMPANY, current.company()));
            current.phones().forEach(p -> seen.add(SignatureChange.PHONE + "|" + p.tel()));
            current.sites().forEach(s -> seen.add(compareKey(SignatureChange.SITE, s)));
        }
        List<Past> out = new ArrayList<>();
        for (int i = senderChanges.size() - 1; i >= 0 && out.size() < MAX_PREVIOUS; i--) {
            SignatureChange change = senderChanges.get(i);
            if (seen.add(compareKey(change.field(), change.before()))) {
                out.add(new Past(change.field(), change.before()));
            }
        }
        return List.copyOf(out);
    }

    private static String compareKey(String field, String value) {
        if (value == null) {
            return field + "|";
        }
        String key = switch (field) {
            case SignatureChange.PHONE -> (value.strip().startsWith("+") ? "+" : "") + value.replaceAll("\\D", "");
            case SignatureChange.SITE -> siteKey(value);
            default -> value.toLowerCase(Locale.ROOT);
        };
        return field + "|" + key;
    }

    private static final class Known {
        private String title;
        private String company;
        private Map<String, SignatureCard.Phone> phones = Map.of();
        private Map<String, String> sites = Map.of();

        List<SignatureChange> update(SignatureCard card) {
            List<SignatureChange> changes = new ArrayList<>();
            title = text(SignatureChange.TITLE, title, card.title(), changes);
            company = text(SignatureChange.COMPANY, company, card.company(), changes);
            if (!card.phones().isEmpty()) {
                Map<String, SignatureCard.Phone> now = keyed(card.phones(), SignatureCard.Phone::tel);
                replacements(SignatureChange.PHONE, phones, now, SignatureCard.Phone::label,
                        SignatureCard.Phone::number, changes);
                phones = now;
            }
            if (!card.sites().isEmpty()) {
                Map<String, String> now = keyed(card.sites(), SignatureHistory::siteKey);
                replacements(SignatureChange.SITE, sites, now, s -> null, s -> s, changes);
                sites = now;
            }
            return changes;
        }

        private static String text(String field, String last, String now, List<SignatureChange> changes) {
            if (now == null || now.isBlank()) {
                return last;
            }
            if (last != null && !last.equalsIgnoreCase(now)) {
                changes.add(new SignatureChange(field, last, now));
            }
            return now;
        }
    }

    private static <T> Map<String, T> keyed(List<T> values, Function<T, String> key) {
        Map<String, T> out = new LinkedHashMap<>();
        for (T value : values) {
            out.putIfAbsent(key.apply(value), value);
        }
        return out;
    }

    /** Pairs each value that disappeared with one that appeared: same label first, then in order. */
    private static <T> void replacements(String field, Map<String, T> before, Map<String, T> after,
                                         Function<T, String> label, Function<T, String> shown,
                                         List<SignatureChange> changes) {
        List<T> gone = new ArrayList<>();
        before.forEach((k, v) -> { if (!after.containsKey(k)) gone.add(v); });
        List<T> added = new ArrayList<>();
        after.forEach((k, v) -> { if (!before.containsKey(k)) added.add(v); });
        if (gone.isEmpty() || added.isEmpty()) {
            return;
        }
        List<T> unpaired = new ArrayList<>();
        for (T old : gone) {
            String oldLabel = label.apply(old);
            T match = oldLabel == null ? null : added.stream()
                    .filter(a -> oldLabel.equalsIgnoreCase(label.apply(a))).findFirst().orElse(null);
            if (match != null) {
                added.remove(match);
                changes.add(new SignatureChange(field, shown.apply(old), shown.apply(match)));
            } else {
                unpaired.add(old);
            }
        }
        for (int i = 0; i < unpaired.size() && i < added.size(); i++) {
            changes.add(new SignatureChange(field, shown.apply(unpaired.get(i)), shown.apply(added.get(i))));
        }
    }

    private static String siteKey(String site) {
        String key = site.toLowerCase(Locale.ROOT);
        return key.endsWith("/") ? key.substring(0, key.length() - 1) : key;
    }
}
