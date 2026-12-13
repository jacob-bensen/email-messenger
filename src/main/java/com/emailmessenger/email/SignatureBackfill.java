package com.emailmessenger.email;

import com.emailmessenger.domain.Message;
import com.emailmessenger.repository.MessageRepository;
import com.emailmessenger.service.MessageSignatureExtractor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

/**
 * Extracts and stores {@code messages.signature} for inbound mail imported
 * before V41. Runs once at startup in batches, each in its own transaction, so
 * a large mailbox does not hold one long transaction. Idempotent: only
 * messages with a null signature are touched ("" marks "none found").
 */
@Component
class SignatureBackfill {

    private static final Logger log = LoggerFactory.getLogger(SignatureBackfill.class);
    static final int BATCH = 200;

    private final MessageRepository messages;
    private final MessageSignatureExtractor signatures;
    private final TransactionTemplate tx;

    SignatureBackfill(MessageRepository messages, MessageSignatureExtractor signatures,
                      PlatformTransactionManager transactionManager) {
        this.messages = messages;
        this.signatures = signatures;
        this.tx = new TransactionTemplate(transactionManager);
    }

    /** "" on a body the extractor cannot read, so one bad message neither stops startup nor repeats. */
    private String extract(Message msg) {
        try {
            return signatures.extract(msg);
        } catch (RuntimeException e) {
            log.warn("Signature backfill skipped message {}: {}", msg.getId(), e.toString());
            return "";
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    public void backfill() {
        int total = 0;
        while (true) {
            Integer done = tx.execute(status -> {
                List<Long> ids = messages.findIdsWithoutSignature(PageRequest.of(0, BATCH));
                List<Message> batch = messages.findAllById(ids);
                for (Message msg : batch) {
                    msg.setSignature(extract(msg));
                }
                messages.saveAll(batch);
                return batch.size();
            });
            if (done == null || done == 0) {
                break;
            }
            total += done;
            if (done < BATCH) {
                break;
            }
        }
        if (total > 0) {
            log.info("Backfilled signature for {} message(s)", total);
        }
    }
}
