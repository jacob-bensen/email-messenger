package com.emailmessenger.email;

/**
 * Published when the user's set of mailboxes or their settings change
 * (connect, Gmail reconnect, removal, signature, mail preferences), from the
 * website or the API alike. Fanned out as the SSE event
 * {@code mailboxes-changed} ({@code docs/API.md} §5.24) so other open clients
 * refetch their mailbox list instead of showing a stale one.
 *
 * @param mailboxId the mailbox concerned; {@code null} for {@link Change#PREFERENCES},
 *                  which are per user
 */
public record MailboxesChangedEvent(Long userId, Change change, Long mailboxId) {

    public enum Change {
        CONNECTED("connected"),
        RECONNECTED("reconnected"),
        REMOVED("removed"),
        SIGNATURE("signature"),
        PREFERENCES("preferences");

        private final String wireName;

        Change(String wireName) {
            this.wireName = wireName;
        }

        public String wireName() {
            return wireName;
        }
    }
}
