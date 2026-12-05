package com.emailmessenger.web;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class UploadedAttachmentsTest {

    @Test
    void keepsOnlyTheLastPathSegment() {
        assertThat(UploadedAttachments.filename("report.pdf")).isEqualTo("report.pdf");
        assertThat(UploadedAttachments.filename("../../etc/passwd")).isEqualTo("passwd");
        assertThat(UploadedAttachments.filename("C:\\Users\\ada\\notes.txt")).isEqualTo("notes.txt");
    }

    @Test
    void aMissingOrEmptyNameFallsBackToAttachment() {
        assertThat(UploadedAttachments.filename(null)).isEqualTo("attachment");
        assertThat(UploadedAttachments.filename("")).isEqualTo("attachment");
        assertThat(UploadedAttachments.filename("dir/")).isEqualTo("attachment");
    }
}
