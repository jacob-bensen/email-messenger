package com.emailmessenger.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Walks a conversation's signed inbound messages in timeline order and notes,
 * per message, what its signature card says that the same sender's earlier
 * cards did not (docs/API.md §5.6 {@code signatureChanges}).
 *
 * <p>Each new card is compared with everything already known about the sender,
 * not just their previous card: people alternate between a short phone
 * signature and a full one, and a value that is merely missing says nothing.
 */
public final class SignatureChanges {

    /** One signed inbound message, in timeline order; {@code message} is its map key. */
    public record Signed<K>(K message, String senderEmail, SignatureCard card) {}

    private SignatureChanges() {}

    public static <K> Map<K, List<SignatureChange>> compute(List<Signed<K>> timeline) {
        Map<String, Known> bySender = new HashMap<>();
        Map<K, List<SignatureChange>> out = new HashMap<>();
        for (Signed<K> signed : timeline) {
            SignatureCard card = signed.card();
            if (card == null || !card.hasDetails() || signed.senderEmail() == null) {
                continue;
            }
            String sender = signed.senderEmail().trim().toLowerCase(Locale.ROOT);
            Known known = bySender.get(sender);
            if (known == null) {
                bySender.put(sender, Known.from(card));
                continue;
            }
            List<SignatureChange> changes = known.absorb(card);
            if (!changes.isEmpty()) {
                out.put(signed.message(), List.copyOf(changes));
            }
        }
        return out;
    }

    /** Everything a sender's signatures have said so far. */
    private static final class Known {
        private String title;
        private String company;
        private final Set<String> tels = new HashSet<>();
        // Label (lower-cased, "" for none) → the last number seen with it.
        private final Map<String, SignatureCard.Phone> lastByLabel = new HashMap<>();
        private final Set<String> sites = new HashSet<>();

        static Known from(SignatureCard card) {
            Known known = new Known();
            known.absorb(card); // a first card is the baseline, not a change
            return known;
        }

        List<SignatureChange> absorb(SignatureCard card) {
            List<SignatureChange> changes = new ArrayList<>();
            if (card.title() != null) {
                if (title != null && !sameText(title, card.title())) {
                    changes.add(new SignatureChange(SignatureChange.TITLE, null, title, card.title(),
                            "Title changed to " + card.title()));
                }
                title = card.title();
            }
            if (card.company() != null) {
                if (company != null && !sameText(company, card.company())) {
                    changes.add(new SignatureChange(SignatureChange.COMPANY, null, company, card.company(),
                            "Company changed to " + card.company()));
                }
                company = card.company();
            }
            Set<String> cardTels = new HashSet<>();
            card.phones().forEach(p -> cardTels.add(p.tel()));
            for (SignatureCard.Phone phone : card.phones()) {
                String labelKey = phone.label() == null ? "" : phone.label().toLowerCase(Locale.ROOT);
                if (!tels.contains(phone.tel())) {
                    SignatureCard.Phone previous = lastByLabel.get(labelKey);
                    changes.add(previous != null && !cardTels.contains(previous.tel())
                            ? new SignatureChange(SignatureChange.PHONE, phone.label(), previous.number(),
                                    phone.number(), capitalize(numberNoun(phone.label())) + " changed to " + phone.number())
                            : new SignatureChange(SignatureChange.PHONE, phone.label(), null, phone.number(),
                                    "New " + numberNoun(phone.label()) + ": " + phone.number()));
                }
                tels.add(phone.tel());
                lastByLabel.put(labelKey, phone);
            }
            for (String site : card.sites()) {
                if (sites.add(siteKey(site))) {
                    changes.add(new SignatureChange(SignatureChange.SITE, null, null, site, "New website: " + site));
                }
            }
            return changes;
        }
    }

    private static boolean sameText(String a, String b) {
        return squash(a).equals(squash(b));
    }

    private static String squash(String s) {
        return s.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    /** "mobile number", "fax number", "phone number" — from the card's label. */
    static String numberNoun(String label) {
        if (label == null || label.isBlank() || label.equalsIgnoreCase("phone")) {
            return "phone number";
        }
        return label.toLowerCase(Locale.ROOT) + " number";
    }

    private static String capitalize(String s) {
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    /** Sites compare without scheme, {@code www.}, case, query, fragment or trailing slash. */
    static String siteKey(String site) {
        String s = site.toLowerCase(Locale.ROOT);
        int cut = s.length();
        for (char c : new char[] {'?', '#'}) {
            int i = s.indexOf(c);
            if (i >= 0 && i < cut) {
                cut = i;
            }
        }
        s = s.substring(0, cut);
        while (s.endsWith("/")) {
            s = s.substring(0, s.length() - 1);
        }
        return s.replaceFirst("^https?://(www\\.)?", "");
    }
}
