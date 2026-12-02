package com.emailmessenger.web;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class UploadedAttachmentsTest {

    @Test
    void namesLoseClientPathsAndFallBackWhenMissing() {
        assertThat(UploadedAttachments.filename("menu.pdf")).isEqualTo("menu.pdf");
        assertThat(UploadedAttachments.filename("C:\\Users\\ada\\menu.pdf")).isEqualTo("menu.pdf");
        assertThat(UploadedAttachments.filename("../../etc/passwd")).isEqualTo("passwd");
        assertThat(UploadedAttachments.filename(null)).isEqualTo("attachment");
        assertThat(UploadedAttachments.filename("")).isEqualTo("attachment");
        assertThat(UploadedAttachments.filename("dir/")).isEqualTo("attachment");
    }

    @Test
    void emptyPartsAreSkippedAndOrderIsKept() {
        var files = UploadedAttachments.from(List.of(
                new MockMultipartFile("attachments", "b.txt", "text/plain", new byte[]{2}),
                new MockMultipartFile("attachments", "empty.txt", "text/plain", new byte[0]),
                new MockMultipartFile("attachments", "a.txt", null, new byte[]{1})));

        assertThat(files).extracting(f -> f.filename()).containsExactly("b.txt", "a.txt");
        assertThat(files.get(1).contentType()).isNull();
        assertThat(UploadedAttachments.from(null)).isEmpty();
    }
}
