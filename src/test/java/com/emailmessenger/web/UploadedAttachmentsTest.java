package com.emailmessenger.web;

import com.emailmessenger.service.OutgoingAttachment;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import static org.assertj.core.api.Assertions.assertThat;

class UploadedAttachmentsTest {

    @Test
    void keepsOnlyTheLastPathSegmentOfTheFileName() {
        assertThat(name("C:\\Users\\ada\\menu.pdf")).isEqualTo("menu.pdf");
        assertThat(name("../../etc/passwd")).isEqualTo("passwd");
        assertThat(name("plain.txt")).isEqualTo("plain.txt");
        assertThat(name("")).isEqualTo("attachment");
        assertThat(name("dir/")).isEqualTo("attachment");
    }

    @Test
    void skipsEmptyPartsAndTreatsNullAsNoFiles() {
        assertThat(UploadedAttachments.from(null)).isEmpty();
        var files = UploadedAttachments.from(new MockMultipartFile[] {
                new MockMultipartFile("attachments", "a.txt", "text/plain", new byte[0]),
                new MockMultipartFile("attachments", "b.txt", "text/plain", new byte[] {1})});
        assertThat(files).extracting(OutgoingAttachment::filename).containsExactly("b.txt");
    }

    private static String name(String original) {
        return UploadedAttachments.filename(new MockMultipartFile("attachments", original, null, new byte[] {1}));
    }
}
