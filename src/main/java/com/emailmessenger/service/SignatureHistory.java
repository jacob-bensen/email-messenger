package com.emailmessenger.service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/**
 * Finds the messages whose signature replaced a contact detail the same
 * sender's earlier signatures showed (docs/API.md §5.6 {@code
 * signatureChanges}). Only replacements are reported: a field missing from a
 * signature, or a phone/site only added or only dropped, is not a change,
 * because people alternate between a full and a short sign-off. The values
 * replaced are also kept per sender as their past details ({@code
 * members[].pastDetails}).
 */
public final class SignatureHistory {

    /** One inbound message's signature card, in timeline order. */
    public record Entry(Long messageId, LocalDateTime sentAt, String senderEmail, SignatureCard card) {}

    /** Changes per message id (only messages that have any); past details per lower-cased sender email. */
    public record Result(Map<Long, List<SignatureChange>> changes, Map<String, List<PastDetail>> past) {

        public List<SignatureChange> changesFor(Long messageId) {
            return changes.getOrDefault(messageId, List.of());
        }

        /** Newest first, at most {@link #MAX_PAST}, leaving out any value {@code shown} still has. */
        public List<PastDetail> pastFor(String email, SignatureCard shown) {
            if (email == null) {
                return List.of();
            }
            return past.getOrDefault(email.toLowerCase(Locale.ROOT), List.of()).stream()
                    .filter(d -> shown == null || !d.isOn(shown))
                    .limit(MAX_PAST)
                    .toList();
        }
    }

    static final int MAX_PAST = 10;

    private SignatureHistory() {}

    public static Result walk(List<Entry> timeline) {
        Map<String, Known> known = new HashMap<>();
        Map<Long, List<SignatureChange>> out = new HashMap<>();
        for (Entry entry : timeline) {
            if (entry.card() == null || entry.senderEmail() == null || entry.messageId() == null) {
                continue;
            }
            Known last = known.computeIfAbsent(entry.senderEmail().toLowerCase(Locale.ROOT), k -> new Known());
            List<SignatureChange> changes = last.update(entry.card());
            if (!changes.isEmpty()) {
                out.put(entry.messageId(), List.copyOf(changes));
                for (SignatureChange change : changes) {
                    last.past.put(change.field() + ":" + PastDetail.key(change.field(), change.before()),
                            new PastDetail(change.field(), change.before(), entry.sentAt()));
                }
            }
        }
        Map<String, List<PastDetail>> past = new HashMap<>();
        known.forEach((email, k) -> {
            List<PastDetail> details = k.past.values().stream()
                    .filter(d -> !k.holds(d))
                    .sorted(Comparator.comparing(PastDetail::until,
                            Comparator.nullsFirst(Comparator.<LocalDateTime>naturalOrder())).reversed())
                    .toList();
            if (!details.isEmpty()) {
                past.put(email, details);
            }
        });
        return new Result(out, past);
    }

    /** Message id → its changes, only for messages that have any. */
    public static Map<Long, List<SignatureChange>> changes(List<Entry> timeline) {
        return walk(timeline).changes();
    }

    private static final class Known {
        private String title;
        private String company;
        private Map<String, SignatureCard.Phone> phones = Map.of();
        private Map<String, String> sites = Map.of();
        // Insertion order breaks ties in walk()'s stable sort by until (title, company, phone, site).
        private final Map<String, PastDetail> past = new LinkedHashMap<>();

        /** The value is (again) part of the latest known signature. */
        boolean holds(PastDetail d) {
            return switch (d.field()) {
                case SignatureChange.TITLE -> d.value().equalsIgnoreCase(title);
                case SignatureChange.COMPANY -> d.value().equalsIgnoreCase(company);
                case SignatureChange.PHONE -> phones.values().stream()
                        .anyMatch(p -> PastDetail.key(SignatureChange.PHONE, p.number()).equals(d.key()));
                default -> sites.containsKey(siteKey(d.value()));
            };
        }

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

    static String siteKey(String site) {
        String key = site.toLowerCase(Locale.ROOT);
        return key.endsWith("/") ? key.substring(0, key.length() - 1) : key;
    }
}
