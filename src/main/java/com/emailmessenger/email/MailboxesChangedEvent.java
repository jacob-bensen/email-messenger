package com.emailmessenger.email;

import java.util.List;

/**
 * Published after a change to the user's mailbox list or mailbox settings
 * commits: connect, Gmail reconnect, removal, signature, or the mail
 * preferences (sync frequency, default sending mailbox). Fanned out as the
 * SSE event {@code mailboxes-changed} ({@code docs/API.md} §5.24) so the
 * user's other clients refetch their mailbox list.
 *
 * @param mailboxIds sorted, distinct ids of the mailboxes that changed; empty
 *                   for a preferences change, which is account-wide
 */
public record MailboxesChangedEvent(Long userId, List<Long> mailboxIds) {

    public MailboxesChangedEvent {
        mailboxIds = mailboxIds.stream().distinct().sorted().toList();
    }

    static MailboxesChangedEvent of(Long userId, Long mailboxId) {
        return new MailboxesChangedEvent(userId, List.of(mailboxId));
    }
}
