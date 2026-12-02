package com.emailmessenger.web;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class UploadedAttachmentsTest {

    @Test
    void keepsOnlyTheLastPathSegmentOfTheClientFilename() {
        assertThat(UploadedAttachments.filename("C:\\Users\\ada\\report.pdf")).isEqualTo("report.pdf");
        assertThat(UploadedAttachments.filename("/tmp/../photo.jpg")).isEqualTo("photo.jpg");
        assertThat(UploadedAttachments.filename("notes.txt")).isEqualTo("notes.txt");
        assertThat(UploadedAttachments.filename(null)).isEqualTo("attachment");
        assertThat(UploadedAttachments.filename("dir/")).isEqualTo("attachment");
    }

    @Test
    void skipsEmptyPartsAndKeepsOrder() {
        var out = UploadedAttachments.of(List.of(
                new MockMultipartFile("files", "a.txt", "text/plain", "a".getBytes()),
                new MockMultipartFile("files", "empty.txt", "text/plain", new byte[0]),
                new MockMultipartFile("files", "b.bin", null, "b".getBytes())));

        assertThat(out).extracting(a -> a.filename()).containsExactly("a.txt", "b.bin");
        assertThat(out.get(1).contentType()).isNull();
    }
}
