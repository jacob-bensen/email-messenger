package com.emailmessenger.web;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import static org.assertj.core.api.Assertions.assertThat;

class UploadedAttachmentsTest {

    @Test
    void keepsOnlyTheLastPathSegmentOfTheName() {
        assertThat(UploadedAttachments.filename("report.pdf")).isEqualTo("report.pdf");
        assertThat(UploadedAttachments.filename("/tmp/x/report.pdf")).isEqualTo("report.pdf");
        assertThat(UploadedAttachments.filename("C:\\Users\\ada\\report.pdf")).isEqualTo("report.pdf");
        assertThat(UploadedAttachments.filename("../../etc/passwd")).isEqualTo("passwd");
        assertThat(UploadedAttachments.filename(null)).isEqualTo("attachment");
        assertThat(UploadedAttachments.filename("")).isEqualTo("attachment");
        assertThat(UploadedAttachments.filename("..")).isEqualTo("attachment");
    }

    @Test
    void skipsEmptyPartsAndKeepsOrder() {
        var files = UploadedAttachments.from(new MultipartFile[]{
                new MockMultipartFile("attachments", "b.txt", "text/plain", "b".getBytes()),
                new MockMultipartFile("attachments", "", null, new byte[0]),
                new MockMultipartFile("attachments", "a.txt", null, "a".getBytes())});

        assertThat(files).extracting(f -> f.filename()).containsExactly("b.txt", "a.txt");
        assertThat(files.get(1).contentType()).isNull();
        assertThat(UploadedAttachments.from(null)).isEmpty();
    }
}
