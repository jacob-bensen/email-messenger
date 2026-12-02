package com.emailmessenger.web;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class UploadedAttachmentsTest {

    @Test
    void keepsOnlyTheLastPathSegmentOfTheFilename() {
        assertThat(UploadedAttachments.filename("report.pdf")).isEqualTo("report.pdf");
        assertThat(UploadedAttachments.filename("C:\\Users\\ada\\photo.jpg")).isEqualTo("photo.jpg");
        assertThat(UploadedAttachments.filename("/tmp/../x/notes.txt")).isEqualTo("notes.txt");
        assertThat(UploadedAttachments.filename("../")).isEqualTo("attachment");
        assertThat(UploadedAttachments.filename(" ")).isEqualTo("attachment");
        assertThat(UploadedAttachments.filename(null)).isEqualTo("attachment");
    }

    @Test
    void dropsEmptyPartsAndKeepsTypeAndBytes() {
        var out = UploadedAttachments.from(List.of(
                new MockMultipartFile("attachments", "", "application/octet-stream", new byte[0]),
                new MockMultipartFile("attachments", "a.txt", "text/plain", "hi".getBytes())));

        assertThat(out).hasSize(1);
        assertThat(out.get(0).filename()).isEqualTo("a.txt");
        assertThat(out.get(0).contentType()).isEqualTo("text/plain");
        assertThat(out.get(0).content()).isEqualTo("hi".getBytes());
        assertThat(UploadedAttachments.from(null)).isEmpty();
    }
}
