package com.emailmessenger.email;

import com.emailmessenger.domain.EmailThread;
import com.emailmessenger.domain.Message;
import com.emailmessenger.repository.EmailThreadRepository;
import com.emailmessenger.repository.MessageRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Removes the MAILER-DAEMON conversations imported before bounces stopped
 * being imported (2026-12-08, {@code docs/API.md} §5.6): a thread is removed
 * only when every message in it is an inbound bounce by
 * {@link DeliveryReportParser#plainTextBounce}'s rule. Each failed bounce is
 * applied first, so the outbound message it names shows "Not delivered" as
 * if the bounce had arrived today. A bounce that threaded into a real
 * conversation stays. Runs once at startup; a second boot finds nothing.
 */
@Component
class BounceCleanup {

    private static final Logger log = LoggerFactory.getLogger(BounceCleanup.class);

    private final EmailThreadRepository threads;
    private final MessageRepository messages;

    BounceCleanup(EmailThreadRepository threads, MessageRepository messages) {
        this.threads = threads;
        this.messages = messages;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void cleanUp() {
        int removed = 0;
        int marked = 0;
        for (EmailThread thread : threads.findWithBounceSenders()) {
            List<DeliveryReportParser.DeliveryReport> reports = new ArrayList<>();
            for (Message m : thread.getMessages()) {
                Optional<DeliveryReportParser.DeliveryReport> report = m.isOutbound()
                        ? Optional.empty()
                        : DeliveryReportParser.plainTextBounce(m.getSender().getEmail(),
                                m.getSubject(), m.getBodyPlain(), m.getInReplyTo());
                if (report.isEmpty()) {
                    reports = null;
                    break;
                }
                reports.add(report.get());
            }
            if (reports == null || reports.isEmpty()) {
                continue;
            }
            List<Message> bounces = thread.getMessages();
            for (int i = 0; i < reports.size(); i++) {
                if (markOriginal(reports.get(i), thread, bounces.get(i))) {
                    marked++;
                }
            }
            threads.delete(thread);
            removed++;
        }
        if (removed > 0) {
            log.info("Removed {} bounce conversation(s); marked {} message(s) not delivered",
                    removed, marked);
        }
    }

    private boolean markOriginal(DeliveryReportParser.DeliveryReport report, EmailThread thread,
                                 Message bounce) {
        if (!report.failed() || report.originalMessageId() == null) {
            return false;
        }
        return messages.findByMessageIdHeaderAndOwner(report.originalMessageId(), thread.getOwner())
                .filter(Message::isOutbound)
                .filter(original -> original.markDeliveryFailed(bounce.getSentAt(), report.error()))
                .map(messages::save)
                .isPresent();
    }
}
