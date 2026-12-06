package com.emailmessenger.service;

/**
 * A change to what the user's Mailboxes or Account screens show, fanned out
 * to every open event stream of that user — including the one that made it —
 * as the SSE event {@link Kind#eventName()} ({@code docs/API.md} §5.24).
 * Carries no payload: clients refetch what they show.
 */
public record SettingsChangedEvent(Long userId, Kind kind) {

    public enum Kind {
        /** Connect, reconnect, remove, signature, default sender or sync frequency. */
        MAILBOXES("mailboxes-changed"),
        /** Display name, email or its verification, signed-in devices. */
        ACCOUNT("account-changed");

        private final String eventName;

        Kind(String eventName) {
            this.eventName = eventName;
        }

        public String eventName() {
            return eventName;
        }
    }

    public static SettingsChangedEvent mailboxes(Long userId) {
        return new SettingsChangedEvent(userId, Kind.MAILBOXES);
    }

    public static SettingsChangedEvent account(Long userId) {
        return new SettingsChangedEvent(userId, Kind.ACCOUNT);
    }
}
