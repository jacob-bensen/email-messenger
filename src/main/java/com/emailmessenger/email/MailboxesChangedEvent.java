package com.emailmessenger.email;

/**
 * Published when the user's set of mailboxes or their settings change
 * (connect, remove, signature, preferences, reconnect). Fanned out as the SSE
 * event {@code mailboxes-changed} ({@code docs/API.md} §5.24).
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
