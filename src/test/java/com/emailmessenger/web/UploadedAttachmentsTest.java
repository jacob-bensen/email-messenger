package com.emailmessenger.web;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class UploadedAttachmentsTest {

    @Test
    void skipsEmptyPartsAndKeepsOrder() {
        var out = UploadedAttachments.from(Arrays.asList(
                new MockMultipartFile("attachments", "b.txt", "text/plain", "b".getBytes()),
                new MockMultipartFile("attachments", "empty.txt", "text/plain", new byte[0]),
                null,
                new MockMultipartFile("attachments", "a.png", null, new byte[] {9})));

        assertThat(out).extracting(a -> a.filename()).containsExactly("b.txt", "a.png");
        assertThat(out.get(1).contentType()).isNull();
        assertThat(out.get(1).content()).containsExactly(9);
    }

    @Test
    void nullMeansNoFiles() {
        assertThat(UploadedAttachments.from(null)).isEmpty();
        assertThat(UploadedAttachments.from(List.of())).isEmpty();
    }

    @Test
    void stripsPathComponentsAndDefaultsAMissingName() {
        assertThat(UploadedAttachments.filename("../../etc/passwd")).isEqualTo("passwd");
        assertThat(UploadedAttachments.filename("C:\\Users\\ada\\photo.jpg")).isEqualTo("photo.jpg");
        assertThat(UploadedAttachments.filename(null)).isEqualTo("attachment");
        assertThat(UploadedAttachments.filename("dir/")).isEqualTo("attachment");
    }
}
