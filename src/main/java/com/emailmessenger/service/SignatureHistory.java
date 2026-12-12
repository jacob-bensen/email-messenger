package com.emailmessenger.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Follows one sender's signature cards through a conversation, oldest first,
 * and reports what each new card changes (docs/API.md §5.6
 * {@code signatureChanges}). Values only accumulate: a field missing from a
 * later card is not a removal, because replies often carry a shorter
 * sign-off than the sender's full signature.
 */
final class SignatureHistory {

    private boolean seen;
    private String title;
    private String company;
    private final Map<String, SignatureCard.Phone> phonesByTel = new LinkedHashMap<>();
    private final Set<String> siteKeys = new HashSet<>();

    /** Records {@code card} and returns how it differs from everything seen before it. */
    List<SignatureChange> next(SignatureCard card) {
        List<SignatureChange> changes = new ArrayList<>();
        boolean first = !seen;
        seen = true;

        if (card.title() != null && !same(card.title(), title)) {
            changes.add(new SignatureChange(SignatureChange.Field.TITLE, null, title, card.title()));
            title = card.title();
        }
        if (card.company() != null && !same(card.company(), company)) {
            changes.add(new SignatureChange(SignatureChange.Field.COMPANY, null, company, card.company()));
            company = card.company();
        }
        for (SignatureCard.Phone phone : card.phones()) {
            if (phonesByTel.containsKey(phone.tel())) {
                continue;
            }
            SignatureCard.Phone replaced = phone.label() == null ? null : phonesByTel.values().stream()
                    .filter(known -> phone.label().equals(known.label()))
                    .findFirst().orElse(null);
            if (replaced != null) {
                phonesByTel.remove(replaced.tel());
            }
            phonesByTel.put(phone.tel(), phone);
            changes.add(new SignatureChange(SignatureChange.Field.PHONE, phone.label(),
                    replaced == null ? null : replaced.number(), phone.number()));
        }
        for (String site : card.sites()) {
            if (siteKeys.add(siteKey(site))) {
                changes.add(new SignatureChange(SignatureChange.Field.SITE, null, null, site));
            }
        }
        return first ? List.of() : List.copyOf(changes);
    }

    private static boolean same(String a, String b) {
        return Objects.equals(comparable(a), comparable(b));
    }

    private static String comparable(String s) {
        return s == null ? null : s.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private static String siteKey(String url) {
        return url.toLowerCase(Locale.ROOT).replaceFirst("^https?://", "").replaceFirst("/+$", "");
    }
}
