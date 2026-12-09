package com.emailmessenger.service;

import java.time.LocalDateTime;

/**
 * One email thread of a merged conversation, counted over the whole
 * conversation (not one page), so the thread chips can name threads whose
 * messages are not on screen yet.
 */
public record ChatThread(Long threadId, String subject, int messageCount, LocalDateTime lastSentAt) {}
