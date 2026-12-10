package com.emailmessenger.service;

import com.emailmessenger.domain.Message;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * Compares each inbound sender's signature with their previous one in the
 * same conversation and reports what changed (docs/API.md §5.6
 * {@code contactChanges}). Only replacements are reported — a detail present
 * in both signatures with a different value. A detail that merely appears or
 * disappears is ignored, because short reply signatures ("Ada", no phone)
 * would otherwise read as removals on almost every message.
 */
final class SignatureChanges {

    private SignatureChanges() {}

    /**
     * Changes per message, for messages in {@code timeline} (timeline order)
     * whose signature differs from the same sender's previous signature.
     * {@code signatureOf} returns a message's signature HTML, "" when none.
     */
    static Map<Message, List<ContactChange>> detect(List<Message> timeline,
                                                    Function<Message, String> signatureOf) {
        Map<Message, List<ContactChange>> out = new IdentityHashMap<>();
        Map<String, SignatureCard> previous = new HashMap<>();
        for (Message msg : timeline) {
            if (msg.isOutbound() || msg.getSender() == null || msg.getSender().getEmail() == null) {
                continue;
            }
            String email = msg.getSender().getEmail();
            String displayName = msg.getSender().getDisplayName();
            SignatureCard card = SignatureParser.parse(signatureOf.apply(msg), displayName, email).orElse(null);
            if (card == null) {
                continue;
            }
            String senderKey = email.trim().toLowerCase(Locale.ROOT);
            SignatureCard before = previous.put(senderKey, card);
            if (before != null) {
                List<ContactChange> changes = compare(before, card,
                        displayName != null && !displayName.isBlank() ? displayName.trim() : email);
                if (!changes.isEmpty()) {
                    out.put(msg, changes);
                }
            }
        }
        return out;
    }

    static List<ContactChange> compare(SignatureCard before, SignatureCard after, String who) {
        List<ContactChange> changes = new ArrayList<>();
        if (replaced(before.title(), after.title())) {
            changes.add(new ContactChange("title", null, before.title(), after.title(),
                    who + "'s job title changed to " + after.title()));
        }
        if (replaced(before.company(), after.company())) {
            changes.add(new ContactChange("company", null, before.company(), after.company(),
                    who + "'s company changed to " + after.company()));
        }
        for (SignatureCard.Phone phone : after.phones()) {
            SignatureCard.Phone old = previousPhone(before, after, phone);
            if (old != null) {
                changes.add(new ContactChange("phone", phone.label(), old.number(), phone.number(),
                        who + "'s " + phoneWord(phone.label()) + " changed to " + phone.number()));
            }
        }
        return changes;
    }

    private static boolean replaced(String before, String after) {
        return before != null && after != null && !before.equalsIgnoreCase(after);
    }

    /**
     * The number {@code phone} replaced: the one phone with the same label in
     * {@code before} (or, when both cards hold a single unlabeled phone, that
     * one), provided the new number is not anywhere in {@code before}.
     */
    private static SignatureCard.Phone previousPhone(SignatureCard before, SignatureCard after,
                                                     SignatureCard.Phone phone) {
        if (before.phones().stream().anyMatch(p -> p.tel().equals(phone.tel()))) {
            return null;
        }
        if (phone.label() == null) {
            boolean single = before.phones().size() == 1 && after.phones().size() == 1
                    && before.phones().get(0).label() == null;
            return single ? before.phones().get(0) : null;
        }
        List<SignatureCard.Phone> sameLabel = before.phones().stream()
                .filter(p -> phone.label().equals(p.label())).toList();
        long newWithLabel = after.phones().stream().filter(p -> Objects.equals(phone.label(), p.label())).count();
        return sameLabel.size() == 1 && newWithLabel == 1 ? sameLabel.get(0) : null;
    }

    private static String phoneWord(String label) {
        return label == null || label.equals("Phone") ? "phone number"
                : label.toLowerCase(Locale.ROOT) + " number";
    }
}
