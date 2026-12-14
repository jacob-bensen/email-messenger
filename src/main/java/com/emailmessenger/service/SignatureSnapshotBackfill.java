package com.emailmessenger.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Snapshots the signatures of inbound mail imported before V41, once, at
 * startup. Idempotent: a message is skipped once it has a snapshot row, so a
 * later boot only finds what is still missing (normally nothing).
 */
@Component
class SignatureSnapshotBackfill {

    private static final Logger log = LoggerFactory.getLogger(SignatureSnapshotBackfill.class);
    private static final int BATCH = 200;

    private final SignatureSnapshotService snapshots;

    SignatureSnapshotBackfill(SignatureSnapshotService snapshots) {
        this.snapshots = snapshots;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void backfill() {
        int total = 0;
        try {
            int done;
            do {
                done = snapshots.backfillBatch(BATCH);
                total += done;
            } while (done == BATCH);
        } catch (RuntimeException e) {
            // A view still parses un-snapshotted messages itself, so a failed
            // backfill only costs speed; the next boot retries.
            log.warn("Signature snapshot backfill stopped after {} message(s)", total, e);
            return;
        }
        if (total > 0) {
            log.info("Backfilled signature snapshots for {} message(s)", total);
        }
    }
}
