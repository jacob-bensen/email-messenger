package com.emailmessenger.email;

import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.User;
import com.emailmessenger.repository.MessageRepository;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Turns incoming bounces into delivery state on the user's sent messages
 * instead of importing them as mail ({@code docs/API.md} §5.6 delivery reports).
 */
@Service
class DeliveryReportService {

    private static final Logger log = LoggerFactory.getLogger(DeliveryReportService.class);

    static final int MAX_ERROR_LENGTH = 500;

    private final MessageRepository messages;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    DeliveryReportService(MessageRepository messages, ApplicationEventPublisher events, Clock clock) {
        this.messages = messages;
        this.events = events;
        this.clock = clock;
    }

    /**
     * Returns true when {@code mime} is a delivery report, which the caller
     * must then not import. A report whose failed recipients point at one of
     * the owner's outbound messages marks that message failed.
     */
    @Transactional
    public boolean consume(MimeMessage mime, User owner) {
        try {
            if (!DeliveryReportParser.isDeliveryReport(mime)) {
                return false;
            }
            Optional<DeliveryReport> report = DeliveryReportParser.parse(mime);
            report.ifPresent(r -> apply(r, owner));
        } catch (MessagingException | IOException e) {
            // Still a bounce: drop it rather than import a MAILER-DAEMON chat.
            log.warn("Unreadable delivery report for user id={}: {}", owner.getId(), e.getMessage());
        }
        return true;
    }

    private void apply(DeliveryReport report, User owner) {
        if (report.failed().isEmpty() || report.originalMessageId() == null) {
            return;
        }
        Optional<Message> original = messages.findByMessageIdHeaderAndOwner(report.originalMessageId(), owner);
        if (original.isEmpty() || !original.get().isOutbound()) {
            return;
        }
        Message message = original.get();
        if (message.markDeliveryFailed(LocalDateTime.now(clock), report.summary(MAX_ERROR_LENGTH))) {
            String key = message.getThread().getConversationKey();
            events.publishEvent(new DeliveryFailedEvent(owner.getId(), key == null ? List.of() : List.of(key)));
        }
    }
}
