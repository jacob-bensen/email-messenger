package com.emailmessenger.service;

import com.emailmessenger.domain.Message;
import org.springframework.stereotype.Component;

/**
 * Reads the signature block out of a message body as sanitized HTML, the
 * same text the signature rail shows. Used at import (stored on
 * {@code messages.signature}) and for messages not extracted yet.
 */
@Component
public class MessageSignatureExtractor {

    private final IMTransformService imTransform;
    private final EmailBodyCleaner bodyCleaner = new EmailBodyCleaner();

    MessageSignatureExtractor(IMTransformService imTransform) {
        this.imTransform = imTransform;
    }

    /** The signature, or "" when none was detected. */
    public String extract(Message msg) {
        if (msg.getBodyHtml() != null && !msg.getBodyHtml().isBlank()) {
            return bodyCleaner.extractSignature(msg.getBodyHtml());
        }
        String signature = imTransform.extractSignature(msg.getBodyPlain());
        return signature.isBlank() ? "" : imTransform.renderMarkdown(signature);
    }

    /** The stored signature, else extracted now (mail imported before V41 and not yet backfilled). */
    public String of(Message msg) {
        return msg.getSignature() != null ? msg.getSignature() : extract(msg);
    }
}
