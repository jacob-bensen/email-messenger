package com.emailmessenger.repository;

import java.time.LocalDateTime;

/** One inbound message's stored signature, for signature history (docs/API.md §5.6). */
public record StoredSignature(Long messageId, LocalDateTime sentAt, String senderEmail,
                              String senderDisplayName, String signature) {}
