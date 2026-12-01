package com.emailmessenger.service;

import com.emailmessenger.domain.Attachment;
import com.emailmessenger.repository.AttachmentRepository;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class AttachmentContentServiceTest {

    @Test
    void filesOverTheCapKeepMetadataOnly() {
        var service = new AttachmentContentService(mock(AttachmentRepository.class), 4);
        Attachment attachment = new Attachment(null, "big.bin", "application/octet-stream", 5L, null);

        service.store(attachment, new byte[5]);
        service.store(attachment, null);

        assertThat(attachment.isContentStored()).isFalse();
        assertThat(attachment.getSizeBytes()).isEqualTo(5L);
    }
}
