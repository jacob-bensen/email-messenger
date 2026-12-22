package com.emailmessenger.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Names nameless contacts of mail imported before V43 from their signatures,
 * at startup. Each is marked once searched, so a later boot skips it.
 */
@Component
class SignatureNameBackfill {

    private static final Logger log = LoggerFactory.getLogger(SignatureNameBackfill.class);
    private static final int BATCH = 200;

    private final ParticipantService participants;

    SignatureNameBackfill(ParticipantService participants) {
        this.participants = participants;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void backfill() {
        int total = 0;
        try {
            int done;
            do {
                done = participants.backfillBatch(BATCH);
                total += done;
            } while (done == BATCH);
        } catch (RuntimeException e) {
            // Only names are missing; the next boot retries.
            log.warn("Signature name backfill stopped after {} contact(s)", total, e);
            return;
        }
        if (total > 0) {
            log.info("Searched the signatures of {} nameless contact(s)", total);
        }
    }
}
