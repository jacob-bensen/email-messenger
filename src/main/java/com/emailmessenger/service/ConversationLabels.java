package com.emailmessenger.service;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Shared formatting for conversation headers and chat-list rows, so a group is
 * labelled identically everywhere ("Ada, Bob +2") and avatars derive the same
 * initials.
 */
public final class ConversationLabels {

    private ConversationLabels() {}

    /** "You" for a self-thread, the single name for a 1:1, or "A, B, C +N" for a group. */
    public static String title(List<String> memberLabels) {
        if (memberLabels.isEmpty()) {
            return "You";
        }
        if (memberLabels.size() == 1) {
            return memberLabels.get(0);
        }
        int shown = Math.min(3, memberLabels.size());
        String names = String.join(", ", memberLabels.subList(0, shown));
        return memberLabels.size() > shown ? names + " +" + (memberLabels.size() - shown) : names;
    }

    /** 1–2 uppercase initials from a display name, falling back to the email local-part. */
    public static String initials(String displayName, String email) {
        String source = (displayName != null && !displayName.isBlank()) ? displayName : email;
        if (source == null || source.isBlank()) {
            return "?";
        }
        if (!source.contains(" ") && source.contains("@")) {
            source = source.substring(0, source.indexOf('@'));
        }
        String[] parts = source.trim().split("\\s+");
        if (parts.length == 0 || parts[0].isBlank()) {
            return "?";
        }
        if (parts.length >= 2 && !parts[1].isBlank()) {
            return (first(parts[0]) + first(parts[1])).toUpperCase(Locale.ROOT);
        }
        return first(parts[0]).toUpperCase(Locale.ROOT);
    }

    /** Website avatar colours; the stylesheet has one {@code .tone-N} per value. */
    private static final int AVATAR_TONES = 8;

    /** A stable avatar colour for an address (or a group's key), whatever its case. */
    public static int avatarTone(String seed) {
        return seed == null ? 0 : Math.floorMod(seed.trim().toLowerCase(Locale.ROOT).hashCode(), AVATAR_TONES);
    }

    private static final Pattern REPLY_PREFIXES =
            Pattern.compile("^(?:\\s*(?:re|fwd?|aw|sv)\\s*(?:\\[\\d+])?\\s*:)+\\s*", Pattern.CASE_INSENSITIVE);

    /** A thread's subject for display: no "Re:" / "Fwd:", and never blank. */
    public static String subject(String raw) {
        if (raw == null) {
            return "(no subject)";
        }
        String stripped = REPLY_PREFIXES.matcher(raw).replaceFirst("").trim();
        return stripped.isEmpty() ? "(no subject)" : stripped;
    }

    /** A whole code point: half an emoji is not valid text. */
    private static String first(String word) {
        return word.substring(0, word.offsetByCodePoints(0, 1));
    }
}
