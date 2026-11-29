package com.emailmessenger.email;

/**
 * Published when the user's mailbox set or mailbox settings change (connect,
 * reconnect, removal, preferences, signature); fanned out as the SSE event
 * {@code mailboxes-changed} ({@code docs/API.md} §5.24).
 */
public record MailboxesChangedEvent(Long userId) {}
