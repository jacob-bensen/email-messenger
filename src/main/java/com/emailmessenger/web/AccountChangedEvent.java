package com.emailmessenger.web;

/**
 * A change to the user's mailboxes or profile, fanned out to every open
 * stream of that user — including the one that made it — as the field-less
 * SSE event {@link Kind#eventName()} ({@code docs/API.md} §5.24), so other
 * devices refetch instead of showing stale settings.
 */
public record AccountChangedEvent(Long userId, Kind kind) {

    public enum Kind {
        MAILBOXES("mailboxes-changed"),
        PROFILE("profile-changed");

        private final String eventName;

        Kind(String eventName) {
            this.eventName = eventName;
        }

        public String eventName() {
            return eventName;
        }
    }

    public static AccountChangedEvent mailboxes(Long userId) {
        return new AccountChangedEvent(userId, Kind.MAILBOXES);
    }

    public static AccountChangedEvent profile(Long userId) {
        return new AccountChangedEvent(userId, Kind.PROFILE);
    }
}
