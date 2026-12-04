package com.emailmessenger.web;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class UploadedAttachmentsTest {

    @Test
    void keepsOnlyTheBaseName() {
        assertThat(UploadedAttachments.filename("C:\\Users\\ada\\menu.pdf")).isEqualTo("menu.pdf");
        assertThat(UploadedAttachments.filename("../../etc/passwd")).isEqualTo("passwd");
        assertThat(UploadedAttachments.filename("photo.jpg")).isEqualTo("photo.jpg");
        assertThat(UploadedAttachments.filename(null)).isEqualTo("attachment");
        assertThat(UploadedAttachments.filename("dir/")).isEqualTo("attachment");
    }

    @Test
    void skipsEmptyParts() {
        assertThat(UploadedAttachments.from(List.of(
                new MockMultipartFile("attachments", "", "application/octet-stream", new byte[0]),
                new MockMultipartFile("attachments", "a.txt", "text/plain", "hi".getBytes()))))
                .singleElement()
                .satisfies(f -> assertThat(f.filename()).isEqualTo("a.txt"));
        assertThat(UploadedAttachments.from(null)).isEmpty();
    }
}
