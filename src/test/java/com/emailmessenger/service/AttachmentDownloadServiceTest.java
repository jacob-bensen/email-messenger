package com.emailmessenger.service;

import com.emailmessenger.domain.Attachment;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AttachmentDownloadServiceTest {

    @Test
    void servesOnlySafeTypesAsThemselves() {
        assertThat(AttachmentDownloadService.servedType("IMAGE/PNG")).isEqualTo("image/png");
        assertThat(AttachmentDownloadService.servedType("application/pdf")).isEqualTo("application/pdf");
        assertThat(AttachmentDownloadService.servedType("image/svg+xml")).isEqualTo("application/octet-stream");
        assertThat(AttachmentDownloadService.servedType("text/html")).isEqualTo("application/octet-stream");
        assertThat(AttachmentDownloadService.servedType(null)).isEqualTo("application/octet-stream");
    }

    @Test
    void keepsBytesOnlyUpToTheCap() {
        var small = new Attachment(null, "a.png", "image/png", 3L, null);
        assertThat(small.storeContent(new byte[3])).isNotNull();
        assertThat(small.isContentStored()).isTrue();
        assertThat(small.isInlineImage()).isTrue();

        var big = new Attachment(null, "b.png", "image/png", null, null);
        assertThat(big.storeContent(new byte[Attachment.MAX_STORED_BYTES + 1])).isNull();
        assertThat(big.isContentStored()).isFalse();
        assertThat(big.isInlineImage()).isFalse();

        var missing = new Attachment(null, "c.pdf", "application/pdf", null, null);
        assertThat(missing.storeContent(null)).isNull();
    }
}
