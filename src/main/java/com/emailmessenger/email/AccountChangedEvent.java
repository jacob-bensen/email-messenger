package com.emailmessenger.email;

/**
 * A change to the user's own settings, fanned out to every open stream of
 * that user as the SSE event {@link Kind#eventName()} with an empty
 * {@code {}} payload ({@code docs/API.md} §5.24). Clients refetch what the
 * kind names rather than reading the change from the event.
 */
public record AccountChangedEvent(Long userId, Kind kind) {

    public enum Kind {
        /** Mailbox connected, reconnected or removed; signature or mail preferences saved. */
        MAILBOXES("mailboxes-changed"),
        /** Display name or email address changed. */
        PROFILE("account-changed");

        private final String eventName;

        Kind(String eventName) {
            this.eventName = eventName;
        }

        public String eventName() {
            return eventName;
        }
    }
}
