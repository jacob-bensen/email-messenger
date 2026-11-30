package com.emailmessenger.email;

/**
 * Published when a user's mailboxes change (connect, reconnect, removal,
 * preferences, signature) so other clients refetch their mailbox and
 * conversation lists ({@code docs/API.md} §5.24 {@code mailboxes-changed}).
 */
public record MailboxesChangedEvent(Long userId) {
}
