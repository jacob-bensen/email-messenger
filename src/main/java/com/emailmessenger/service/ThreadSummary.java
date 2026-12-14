package com.emailmessenger.service;

import java.time.LocalDateTime;

/**
 * One email thread of a merged conversation, for the thread filter chips
 * (docs/API.md §5.6 {@code threads}). {@code lastSentAt} is its newest
 * message's sent-at, or null when none of its messages has one.
 */
public record ThreadSummary(Long id, String subject, int messageCount, LocalDateTime lastSentAt) {}
