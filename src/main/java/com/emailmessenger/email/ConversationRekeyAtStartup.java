package com.emailmessenger.email;

import com.emailmessenger.domain.User;
import com.emailmessenger.repository.EmailThreadRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Repairs missing or stale conversation keys at startup: threads that predate
 * the column (V32), and ones left behind by address changes made before keys
 * followed them. In-app rather than in SQL so it reuses the hashing of
 * {@link ConversationRekeyService}. Writes nothing when every key is right.
 */
@Component
class ConversationRekeyAtStartup {

    private static final Logger log = LoggerFactory.getLogger(ConversationRekeyAtStartup.class);

    private final EmailThreadRepository threads;
    private final ConversationRekeyService rekeyService;

    ConversationRekeyAtStartup(EmailThreadRepository threads, ConversationRekeyService rekeyService) {
        this.threads = threads;
        this.rekeyService = rekeyService;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void rekeyAll() {
        for (User owner : threads.findOwners()) {
            // One transaction per owner, so one failure does not undo the others.
            try {
                int changed = rekeyService.rekey(owner);
                if (changed > 0) {
                    log.info("Re-keyed {} thread(s) of user {}", changed, owner.getId());
                }
            } catch (RuntimeException e) {
                log.warn("Re-keying user {} failed; retried at the next start", owner.getId(), e);
            }
        }
    }
}
