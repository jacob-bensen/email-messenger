package com.emailmessenger.service;

import com.emailmessenger.domain.Message;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Walks a conversation's inbound messages in timeline order and reports, per
 * message, which signature fields changed (docs/API.md §5.6
 * {@code signatureChanges}). Computed on read from the stored bodies; nothing
 * is persisted.
 *
 * <p>A field changes when a message's signature holds a value of it that
 * none of that sender's earlier signatures in the conversation held, and an
 * earlier signature had some value for it. Comparing against everything seen
 * (not only the previous signature) keeps a short reply sign-off that drops
 * the office line, followed by the full one again, from flapping.
 */
final class SignatureHistory {

    private record Value(String comparable, String display) {}

    private static final class FieldState {
        final Set<String> seen = new HashSet<>();
        List<Value> last = List.of();
    }

    private SignatureHistory() {}

    /**
     * Message id → its changes, only for messages that have some.
     * {@code signatureOf} returns a message's signature HTML ("" for none).
     */
    static Map<Long, List<SignatureChange>> changes(List<Message> timeline, Function<Message, String> signatureOf) {
        Map<String, Map<SignatureChange.Field, FieldState>> bySender = new HashMap<>();
        Map<Long, List<SignatureChange>> out = new HashMap<>();
        for (Message msg : timeline) {
            if (msg.isOutbound() || msg.getSender() == null || msg.getSender().getEmail() == null) {
                continue;
            }
            String signature = signatureOf.apply(msg);
            if (signature == null || signature.isBlank()) {
                continue;
            }
            var card = SignatureParser.parse(signature, msg.getSender().getDisplayName(), msg.getSender().getEmail());
            if (card.isEmpty()) {
                continue;
            }
            var states = bySender.computeIfAbsent(msg.getSender().getEmail().trim().toLowerCase(Locale.ROOT),
                    k -> new EnumMap<>(SignatureChange.Field.class));
            List<SignatureChange> changes = new ArrayList<>();
            for (var entry : values(card.get()).entrySet()) {
                FieldState state = states.computeIfAbsent(entry.getKey(), k -> new FieldState());
                List<Value> now = entry.getValue();
                boolean hasNew = now.stream().anyMatch(v -> !state.seen.contains(v.comparable()));
                if (hasNew && !state.last.isEmpty()) {
                    changes.add(new SignatureChange(entry.getKey(), join(state.last), join(now)));
                }
                now.forEach(v -> state.seen.add(v.comparable()));
                if (!now.isEmpty()) {
                    state.last = now;
                }
            }
            if (!changes.isEmpty() && msg.getId() != null) {
                out.put(msg.getId(), List.copyOf(changes));
            }
        }
        return out;
    }

    private static Map<SignatureChange.Field, List<Value>> values(SignatureCard card) {
        Map<SignatureChange.Field, List<Value>> fields = new LinkedHashMap<>();
        fields.put(SignatureChange.Field.TITLE, text(card.title()));
        fields.put(SignatureChange.Field.COMPANY, text(card.company()));
        fields.put(SignatureChange.Field.PHONE,
                card.phones().stream().map(p -> new Value(p.tel(), p.number())).toList());
        fields.put(SignatureChange.Field.SITE,
                card.sites().stream().map(s -> new Value(siteKey(s), s)).toList());
        return fields;
    }

    private static List<Value> text(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        String display = value.strip().replaceAll("\\s+", " ");
        return List.of(new Value(display.toLowerCase(Locale.ROOT), display));
    }

    private static String siteKey(String url) {
        String key = url.toLowerCase(Locale.ROOT).replaceFirst("^https?://", "").replaceFirst("^www\\.", "");
        return key.endsWith("/") ? key.substring(0, key.length() - 1) : key;
    }

    private static String join(List<Value> values) {
        return String.join(", ", values.stream().map(Value::display).toList());
    }
}
