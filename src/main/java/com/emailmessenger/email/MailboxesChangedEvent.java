package com.emailmessenger.email;

/**
 * Published when a user's set of mailboxes or their settings change
 * (connect, Gmail reconnect, removal, signature, mail preferences). Listeners
 * fan it out to that user's open streams as {@code mailboxes-changed}
 * ({@code docs/API.md} §5.24).
 */
public record MailboxesChangedEvent(Long userId, Change change) {

    public enum Change {
        CONNECTED("connected"),
        REMOVED("removed"),
        UPDATED("updated");

        private final String wireName;

        Change(String wireName) {
            this.wireName = wireName;
        }

        public String wireName() {
            return wireName;
        }
    }
}
