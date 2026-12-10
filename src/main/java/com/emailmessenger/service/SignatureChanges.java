package com.emailmessenger.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Diffs two signature cards from the same sender. Only additions and
 * replacements are reported: a signature that leaves a field out is far more
 * often a shorter variant (a phone sign-off, a reply footer) than a real
 * removal, so absences never produce a change.
 */
final class SignatureChanges {

    private SignatureChanges() {}

    static List<SignatureChange> between(SignatureCard previous, SignatureCard current) {
        List<SignatureChange> changes = new ArrayList<>();
        textChange(SignatureChange.TITLE, previous.title(), current.title(), changes);
        textChange(SignatureChange.COMPANY, previous.company(), current.company(), changes);
        phoneChanges(previous.phones(), current.phones(), changes);
        siteChanges(previous.sites(), current.sites(), changes);
        return List.copyOf(changes);
    }

    /**
     * What is known about the sender after {@code current}: its values, plus
     * the earlier ones it left out and did not replace. The next card is
     * diffed against this, so a short signature in between does not make the
     * full one after it look new again.
     */
    static SignatureCard known(SignatureCard previous, SignatureCard current, List<SignatureChange> changes) {
        List<SignatureCard.Phone> phones = new ArrayList<>(current.phones());
        for (SignatureCard.Phone old : previous.phones()) {
            boolean kept = phones.stream().anyMatch(p -> sameNumber(p.tel(), old.tel()));
            boolean replaced = changes.stream()
                    .anyMatch(c -> SignatureChange.PHONE.equals(c.field()) && old.number().equals(c.from()));
            if (!kept && !replaced) {
                phones.add(old);
            }
        }
        List<String> sites = new ArrayList<>(current.sites());
        for (String old : previous.sites()) {
            boolean kept = sites.stream().anyMatch(s -> siteKey(s).equals(siteKey(old)));
            boolean replaced = changes.stream()
                    .anyMatch(c -> SignatureChange.SITE.equals(c.field()) && old.equals(c.from()));
            if (!kept && !replaced) {
                sites.add(old);
            }
        }
        return new SignatureCard(current.text(),
                current.title() != null ? current.title() : previous.title(),
                current.company() != null ? current.company() : previous.company(),
                List.copyOf(phones), List.copyOf(sites));
    }

    private static void textChange(String field, String before, String after, List<SignatureChange> out) {
        if (after == null || (before != null && before.strip().equalsIgnoreCase(after.strip()))) {
            return;
        }
        out.add(new SignatureChange(field, null, before, after));
    }

    private static void phoneChanges(List<SignatureCard.Phone> before, List<SignatureCard.Phone> after,
                                     List<SignatureChange> out) {
        List<SignatureCard.Phone> gone = new ArrayList<>(before);
        List<SignatureCard.Phone> added = new ArrayList<>();
        for (SignatureCard.Phone phone : after) {
            SignatureCard.Phone same = gone.stream().filter(p -> sameNumber(p.tel(), phone.tel())).findFirst().orElse(null);
            if (same != null) {
                gone.remove(same);
            } else {
                added.add(phone);
            }
        }
        for (SignatureCard.Phone phone : added) {
            SignatureCard.Phone replaced = phone.label() == null ? null : gone.stream()
                    .filter(p -> phone.label().equalsIgnoreCase(p.label())).findFirst().orElse(null);
            // One number swapped for one other: a replacement, unless their labels say otherwise.
            if (replaced == null && added.size() == 1 && gone.size() == 1
                    && (phone.label() == null || gone.get(0).label() == null)) {
                replaced = gone.get(0);
            }
            if (replaced != null) {
                gone.remove(replaced);
            }
            String label = phone.label() != null ? phone.label() : replaced == null ? null : replaced.label();
            out.add(new SignatureChange(SignatureChange.PHONE, label,
                    replaced == null ? null : replaced.number(), phone.number()));
        }
    }

    private static void siteChanges(List<String> before, List<String> after, List<SignatureChange> out) {
        List<String> gone = new ArrayList<>(before);
        List<String> added = new ArrayList<>();
        for (String site : after) {
            String same = gone.stream().filter(s -> siteKey(s).equals(siteKey(site))).findFirst().orElse(null);
            if (same != null) {
                gone.remove(same);
            } else {
                added.add(site);
            }
        }
        boolean oneForOne = added.size() == 1 && gone.size() == 1;
        for (String site : added) {
            out.add(new SignatureChange(SignatureChange.SITE, null, oneForOne ? gone.get(0) : null, site));
        }
    }

    /**
     * Same number written two ways: "+44 7700 900123" and "07700 900123"
     * match when one's digits, without trunk zeros, end the other's.
     */
    static boolean sameNumber(String a, String b) {
        String x = a.replaceAll("\\D", "").replaceFirst("^0+", "");
        String y = b.replaceAll("\\D", "").replaceFirst("^0+", "");
        if (x.length() < 7 || y.length() < 7) {
            return x.equals(y);
        }
        return x.endsWith(y) || y.endsWith(x);
    }

    private static String siteKey(String url) {
        return url.toLowerCase(Locale.ROOT)
                .replaceFirst("^https?://", "")
                .replaceFirst("^www\\.", "")
                .replaceFirst("/+$", "");
    }
}
