package com.emailmessenger.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * Compares each person's signature card with the one on their previous signed
 * message (docs/API.md §5.6 {@code contactChanges}). Conservative on purpose:
 * replies often carry a trimmed signature, so a field counts as changed only
 * when both cards have it and the values differ — a missing title or a
 * dropped second phone number is not a change.
 */
final class ContactChanges {

    private ContactChanges() {}

    /** One inbound message's sender and parsed card, in timeline order. */
    record Signed(Long messageId, String senderEmail, SignatureCard card) {}

    /** Message id → its changes; messages without changes are absent. */
    static Map<Long, List<ContactChange>> detect(List<Signed> timeline) {
        Map<String, SignatureCard> previous = new HashMap<>();
        Map<Long, List<ContactChange>> out = new HashMap<>();
        for (Signed signed : timeline) {
            if (signed.card() == null || !signed.card().hasDetails() || signed.senderEmail() == null) {
                continue;
            }
            String who = signed.senderEmail().trim().toLowerCase(Locale.ROOT);
            SignatureCard before = previous.put(who, signed.card());
            if (before != null) {
                List<ContactChange> changes = between(before, signed.card());
                if (!changes.isEmpty()) {
                    out.put(signed.messageId(), changes);
                }
            }
        }
        return out;
    }

    static List<ContactChange> between(SignatureCard before, SignatureCard after) {
        List<ContactChange> changes = new ArrayList<>();
        text(changes, ContactChange.Field.TITLE, before.title(), after.title());
        text(changes, ContactChange.Field.COMPANY, before.company(), after.company());
        list(changes, ContactChange.Field.PHONE,
                keyed(before.phones(), SignatureCard.Phone::tel, SignatureCard.Phone::number),
                keyed(after.phones(), SignatureCard.Phone::tel, SignatureCard.Phone::number));
        list(changes, ContactChange.Field.SITE,
                keyed(before.sites(), ContactChanges::siteKey, Function.identity()),
                keyed(after.sites(), ContactChanges::siteKey, Function.identity()));
        return List.copyOf(changes);
    }

    private static void text(List<ContactChange> changes, ContactChange.Field field, String before, String after) {
        if (before == null || after == null) {
            return;
        }
        if (!comparable(before).equals(comparable(after))) {
            changes.add(new ContactChange(field, before.strip(), after.strip()));
        }
    }

    /** Changed when both have values and neither set contains the other. */
    private static void list(List<ContactChange> changes, ContactChange.Field field,
                             Map<String, String> before, Map<String, String> after) {
        if (before.isEmpty() || after.isEmpty()
                || before.keySet().containsAll(after.keySet())
                || after.keySet().containsAll(before.keySet())) {
            return;
        }
        changes.add(new ContactChange(field, only(before, after), only(after, before)));
    }

    private static String only(Map<String, String> in, Map<String, String> notIn) {
        List<String> values = new ArrayList<>();
        in.forEach((key, display) -> {
            if (!notIn.containsKey(key)) {
                values.add(display);
            }
        });
        return String.join(", ", values);
    }

    private static <T> Map<String, String> keyed(List<T> items, Function<T, String> key,
                                                 Function<T, String> display) {
        Map<String, String> out = new LinkedHashMap<>();
        for (T item : items) {
            out.putIfAbsent(Objects.requireNonNull(key.apply(item)), display.apply(item));
        }
        return out;
    }

    private static String siteKey(String url) {
        return url.toLowerCase(Locale.ROOT).replaceFirst("^https?://", "")
                .replaceFirst("^www\\.", "").replaceFirst("/+$", "");
    }

    private static String comparable(String value) {
        return value.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }
}
