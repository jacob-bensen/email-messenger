package com.emailmessenger.email;

/**
 * Published when an imported bounce is matched to one of the user's outbound
 * messages; fanned out as the SSE event {@code delivery-failed}
 * ({@code docs/API.md} §5.24) once the import commits.
 */
public record DeliveryFailedEvent(Long userId, String conversationKey) {}
