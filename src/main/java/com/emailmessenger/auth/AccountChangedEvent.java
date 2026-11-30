package com.emailmessenger.auth;

/**
 * Published when what an account view shows changes (display name, email,
 * signed-in devices) so other clients refetch it
 * ({@code docs/API.md} §5.24 {@code account-changed}).
 */
public record AccountChangedEvent(Long userId) {
}
