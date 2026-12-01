package com.emailmessenger.service;

import com.emailmessenger.domain.Message;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AttachmentStoreTest {

    private final AttachmentStore store = new AttachmentStore(null, null, 4);
    private final Message message = new Message(null, null, "s", "b", null, null);

    @Test
    void keepsBytesUpToTheCap() {
        AttachmentStore.Pending pending = store.attach(message, "a.txt", "text/plain", null, new byte[4]);

        assertThat(pending.content()).hasSize(4);
        assertThat(pending.attachment().isDownloadable()).isTrue();
        assertThat(pending.attachment().getSizeBytes()).isEqualTo(4);
        assertThat(message.getAttachments()).containsExactly(pending.attachment());
    }

    @Test
    void overTheCapKeepsMetadataOnly() {
        AttachmentStore.Pending pending = store.attach(message, "big.bin", null, null, new byte[5]);

        assertThat(pending.content()).isNull();
        assertThat(pending.attachment().isDownloadable()).isFalse();
        assertThat(pending.attachment().getSizeBytes()).isEqualTo(5);
    }

    @Test
    void unknownBytesKeepTheReportedSize() {
        AttachmentStore.Pending pending = store.attach(message, "big.bin", null, 9_000L, null);

        assertThat(pending.attachment().isDownloadable()).isFalse();
        assertThat(pending.attachment().getSizeBytes()).isEqualTo(9_000L);
    }
}
