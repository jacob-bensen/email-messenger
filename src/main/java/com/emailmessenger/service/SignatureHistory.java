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
 * signatureChanges}), and each sender's replaced details ({@code
 * members[].pastDetails}). Only replacements are reported: a field missing
 * from a signature, or a phone/site only added or only dropped, is not a
 * change, because people alternate between a full and a short sign-off.
 */
public final class SignatureHistory {

    static final int MAX_PAST_DETAILS = 10;

    /** One inbound message's signature card. */
    public record Entry(Long messageId, String senderEmail, LocalDateTime sentAt, SignatureCard card) {}

    /** A detail a later signature replaced; {@code replacedAt} is when that signature was sent. */
    public record PastDetail(String field, String value, LocalDateTime replacedAt) {

        /** "phone number", "job title", … */
        public String fieldLabel() {
            return new SignatureChange(field, value, value).fieldLabel();
        }
    }

    /** Changes by message id (only messages that have any) and past details by lowercased sender email. */
    public record Result(Map<Long, List<SignatureChange>> changes, Map<String, List<PastDetail>> pastDetails) {

        public List<PastDetail> pastFor(String email) {
            return email == null ? List.of() : pastDetails.getOrDefault(email.toLowerCase(Locale.ROOT), List.of());
        }
    }

    /** Timeline order: sent-at (missing last), then message id. */
    public static final Comparator<Entry> TIMELINE = Comparator
            .comparing(Entry::sentAt, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(Entry::messageId, Comparator.nullsLast(Comparator.naturalOrder()));

    private SignatureHistory() {}

    /** Message id → its changes, only for messages that have any. */
    public static Map<Long, List<SignatureChange>> changes(List<Entry> timeline) {
        return of(timeline).changes();
    }

    /** Walks {@code entries} in {@link #TIMELINE} order (sorted here). */
    public static Result of(List<Entry> entries) {
        List<Entry> timeline = new ArrayList<>(entries);
        timeline.sort(TIMELINE);
        Map<String, Known> known = new HashMap<>();
        Map<Long, List<SignatureChange>> out = new HashMap<>();
        for (Entry entry : timeline) {
            if (entry.card() == null || entry.senderEmail() == null || entry.messageId() == null) {
                continue;
            }
            Known last = known.computeIfAbsent(entry.senderEmail().toLowerCase(Locale.ROOT), k -> new Known());
            List<SignatureChange> changes = last.update(entry.card(), entry.sentAt());
            if (!changes.isEmpty()) {
                out.put(entry.messageId(), List.copyOf(changes));
            }
        }
        Map<String, List<PastDetail>> past = new HashMap<>();
        known.forEach((email, k) -> {
            List<PastDetail> details = k.pastDetails();
            if (!details.isEmpty()) {
                past.put(email, details);
            }
        });
        return new Result(out, past);
    }

    private record Replaced(String field, String key, PastDetail detail) {}

    private static final class Known {
        private String title;
        private String company;
        private Map<String, SignatureCard.Phone> phones = Map.of();
        private Map<String, String> sites = Map.of();
        private final List<Replaced> replaced = new ArrayList<>();

        List<SignatureChange> update(SignatureCard card, LocalDateTime sentAt) {
            List<SignatureChange> changes = new ArrayList<>();
            title = text(SignatureChange.TITLE, title, card.title(), changes, sentAt);
            company = text(SignatureChange.COMPANY, company, card.company(), changes, sentAt);
            if (!card.phones().isEmpty()) {
                Map<String, SignatureCard.Phone> now = keyed(card.phones(), SignatureCard.Phone::tel);
                replacements(SignatureChange.PHONE, phones, now, SignatureCard.Phone::label,
                        SignatureCard.Phone::number, changes, sentAt);
                phones = now;
            }
            if (!card.sites().isEmpty()) {
                Map<String, String> now = keyed(card.sites(), SignatureHistory::siteKey);
                replacements(SignatureChange.SITE, sites, now, s -> null, s -> s, changes, sentAt);
                sites = now;
            }
            return changes;
        }

        private String text(String field, String last, String now, List<SignatureChange> changes,
                            LocalDateTime sentAt) {
            if (now == null || now.isBlank()) {
                return last;
            }
            if (last != null && !last.equalsIgnoreCase(now)) {
                changes.add(new SignatureChange(field, last, now));
                replaced.add(new Replaced(field, last.toLowerCase(Locale.ROOT), new PastDetail(field, last, sentAt)));
            }
            return now;
        }

        /** Pairs each value that disappeared with one that appeared: same label first, then in order. */
        private <T> void replacements(String field, Map<String, T> before, Map<String, T> after,
                                      Function<T, String> label, Function<T, String> shown,
                                      List<SignatureChange> changes, LocalDateTime sentAt) {
            List<Map.Entry<String, T>> gone = new ArrayList<>();
            before.entrySet().forEach(e -> { if (!after.containsKey(e.getKey())) gone.add(e); });
            List<T> added = new ArrayList<>();
            after.forEach((k, v) -> { if (!before.containsKey(k)) added.add(v); });
            if (gone.isEmpty() || added.isEmpty()) {
                return;
            }
            List<Map.Entry<String, T>> unpaired = new ArrayList<>();
            List<Map.Entry<String, T>> paired = new ArrayList<>();
            List<T> partners = new ArrayList<>();
            for (Map.Entry<String, T> old : gone) {
                String oldLabel = label.apply(old.getValue());
                T match = oldLabel == null ? null : added.stream()
                        .filter(a -> oldLabel.equalsIgnoreCase(label.apply(a))).findFirst().orElse(null);
                if (match != null) {
                    added.remove(match);
                    paired.add(old);
                    partners.add(match);
                } else {
                    unpaired.add(old);
                }
            }
            for (int i = 0; i < unpaired.size() && i < added.size(); i++) {
                paired.add(unpaired.get(i));
                partners.add(added.get(i));
            }
            for (int i = 0; i < paired.size(); i++) {
                String was = shown.apply(paired.get(i).getValue());
                changes.add(new SignatureChange(field, was, shown.apply(partners.get(i))));
                replaced.add(new Replaced(field, paired.get(i).getKey(), new PastDetail(field, was, sentAt)));
            }
        }

        /** Newest first, one per field + value, without values the latest signatures show again. */
        List<PastDetail> pastDetails() {
            // Stable sort: details replaced by the same message keep field order.
            List<Replaced> newestFirst = new ArrayList<>(replaced);
            newestFirst.sort(Comparator.comparing((Replaced r) -> r.detail().replacedAt(),
                    Comparator.nullsLast(Comparator.reverseOrder())));
            Map<String, PastDetail> byKey = new LinkedHashMap<>();
            for (Replaced r : newestFirst) {
                if (byKey.size() >= MAX_PAST_DETAILS) {
                    break;
                }
                if (!isCurrent(r)) {
                    byKey.putIfAbsent(r.field() + "\n" + r.key(), r.detail());
                }
            }
            return List.copyOf(byKey.values());
        }

        private boolean isCurrent(Replaced r) {
            return switch (r.field()) {
                case SignatureChange.TITLE -> title != null && title.equalsIgnoreCase(r.key());
                case SignatureChange.COMPANY -> company != null && company.equalsIgnoreCase(r.key());
                case SignatureChange.PHONE -> phones.containsKey(r.key());
                default -> sites.containsKey(r.key());
            };
        }
    }

    private static <T> Map<String, T> keyed(List<T> values, Function<T, String> key) {
        Map<String, T> out = new LinkedHashMap<>();
        for (T value : values) {
            out.putIfAbsent(key.apply(value), value);
        }
        return out;
    }

    static String siteKey(String site) {
        String key = site.toLowerCase(Locale.ROOT);
        return key.endsWith("/") ? key.substring(0, key.length() - 1) : key;
    }
}
