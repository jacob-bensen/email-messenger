package com.emailmessenger.web;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class UploadedAttachmentsTest {

    @Test
    void keepsOrderSkipsEmptyPartsAndDefaultsTheType() {
        var out = UploadedAttachments.from(Arrays.asList(
                new MockMultipartFile("attachments", "a.txt", "text/plain", new byte[] {1}),
                new MockMultipartFile("attachments", "empty.txt", "text/plain", new byte[0]),
                null,
                new MockMultipartFile("attachments", "b.bin", null, new byte[] {2})));

        assertThat(out).extracting(f -> f.filename()).containsExactly("a.txt", "b.bin");
        assertThat(out.get(1).contentType()).isEqualTo("application/octet-stream");
        assertThat(UploadedAttachments.from(null)).isEmpty();
        assertThat(UploadedAttachments.from(List.of())).isEmpty();
    }

    @Test
    void filenamesLoseAnyClientPath() {
        assertThat(UploadedAttachments.filename("C:\\Users\\ada\\cat.jpg")).isEqualTo("cat.jpg");
        assertThat(UploadedAttachments.filename("../../etc/passwd")).isEqualTo("passwd");
        assertThat(UploadedAttachments.filename("dir/")).isEqualTo("attachment");
        assertThat(UploadedAttachments.filename(null)).isEqualTo("attachment");
        assertThat(UploadedAttachments.filename("menü.pdf")).isEqualTo("menü.pdf");
    }
}
