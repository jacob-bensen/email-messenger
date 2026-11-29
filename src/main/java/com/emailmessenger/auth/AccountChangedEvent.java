package com.emailmessenger.auth;

/**
 * Published when what {@code GET /api/v1/me} shows changes (display name,
 * email); fanned out as the SSE event {@code account-changed}
 * ({@code docs/API.md} §5.24).
 */
public record AccountChangedEvent(Long userId) {}
