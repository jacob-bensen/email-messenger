package com.emailmessenger.email;

/**
 * Published when a user's mailboxes or mail preferences change (connect,
 * reconnect, removal, signature, sync frequency, default sending mailbox).
 * Fanned out to every open stream of that user as {@code mailboxes-changed}
 * ({@code docs/API.md} §5.24) so other devices refetch their mailbox list.
 */
public record MailboxesChangedEvent(Long userId) {
}
