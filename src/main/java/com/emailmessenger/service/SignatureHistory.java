package com.emailmessenger.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Walks one sender's signature cards oldest first and reports where a contact
 * detail changed (docs/API.md §5.6 {@code signatureChange}). Only a value
 * never seen before, replacing one that existed, counts: reply signatures are
 * often abbreviated, so an omitted phone or a missing title is not a change,
 * and neither is a detail appearing for the first time.
 */
final class SignatureHistory {

    private final String senderLabel;
    private final Set<String> seenTels = new HashSet<>();
    private final Set<String> seenSites = new HashSet<>();
    private final Set<String> seenTitles = new HashSet<>();
    private final Set<String> seenCompanies = new HashSet<>();
    private List<String> lastPhones = List.of();
    private List<String> lastSites = List.of();
    private String lastTitle;
    private String lastCompany;

    SignatureHistory(String senderLabel) {
        this.senderLabel = senderLabel;
    }

    /** Records {@code card} and returns the change it shows against everything seen before. */
    Optional<SignatureChange> next(SignatureCard card) {
        List<SignatureChange.Field> fields = new ArrayList<>();

        List<String> numbers = card.phones().stream().map(SignatureCard.Phone::number).toList();
        boolean newPhone = card.phones().stream().anyMatch(p -> !seenTels.contains(p.tel()));
        if (newPhone && !lastPhones.isEmpty()) {
            fields.add(new SignatureChange.Field(SignatureChange.Kind.PHONE,
                    String.join(", ", lastPhones), String.join(", ", numbers)));
        }
        if (changed(card.title(), lastTitle, seenTitles)) {
            fields.add(new SignatureChange.Field(SignatureChange.Kind.TITLE, lastTitle, card.title()));
        }
        if (changed(card.company(), lastCompany, seenCompanies)) {
            fields.add(new SignatureChange.Field(SignatureChange.Kind.COMPANY, lastCompany, card.company()));
        }
        boolean newSite = card.sites().stream().anyMatch(s -> !seenSites.contains(siteKey(s)));
        if (newSite && !lastSites.isEmpty()) {
            fields.add(new SignatureChange.Field(SignatureChange.Kind.SITE,
                    String.join(", ", lastSites), String.join(", ", card.sites())));
        }

        card.phones().forEach(p -> seenTels.add(p.tel()));
        card.sites().forEach(s -> seenSites.add(siteKey(s)));
        if (!numbers.isEmpty()) {
            lastPhones = numbers;
        }
        if (!card.sites().isEmpty()) {
            lastSites = card.sites();
        }
        if (card.title() != null) {
            seenTitles.add(card.title().toLowerCase(Locale.ROOT));
            lastTitle = card.title();
        }
        if (card.company() != null) {
            seenCompanies.add(card.company().toLowerCase(Locale.ROOT));
            lastCompany = card.company();
        }

        return fields.isEmpty() ? Optional.empty()
                : Optional.of(new SignatureChange(summary(fields), List.copyOf(fields)));
    }

    private static boolean changed(String value, String last, Set<String> seen) {
        return value != null && last != null && !seen.contains(value.toLowerCase(Locale.ROOT));
    }

    private String summary(List<SignatureChange.Field> fields) {
        List<String> nouns = fields.stream().map(f -> f.kind().noun()).toList();
        String joined = nouns.size() == 1 ? nouns.get(0)
                : String.join(", ", nouns.subList(0, nouns.size() - 1)) + " and " + nouns.get(nouns.size() - 1);
        return senderLabel + "'s " + joined + " changed";
    }

    static String siteKey(String url) {
        String s = url.toLowerCase(Locale.ROOT).replaceFirst("^https?://", "").replaceFirst("^www\\.", "");
        while (s.endsWith("/")) {
            s = s.substring(0, s.length() - 1);
        }
        return s;
    }

    /**
     * Changes per message id for the inbound messages of {@code cardsInOrder},
     * which maps message id → that message's card, oldest first, for one sender.
     */
    static Map<Long, SignatureChange> changes(String senderLabel, Map<Long, SignatureCard> cardsInOrder) {
        SignatureHistory history = new SignatureHistory(senderLabel);
        Map<Long, SignatureChange> out = new LinkedHashMap<>();
        cardsInOrder.forEach((id, card) -> history.next(card).ifPresent(c -> out.put(id, c)));
        return out;
    }
}
