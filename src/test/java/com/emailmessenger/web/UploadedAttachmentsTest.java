package com.emailmessenger.web;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class UploadedAttachmentsTest {

    @Test
    void keepsOnlyTheLastPathSegment() {
        assertThat(UploadedAttachments.filename("menu.pdf")).isEqualTo("menu.pdf");
        assertThat(UploadedAttachments.filename("../../menu.pdf")).isEqualTo("menu.pdf");
        assertThat(UploadedAttachments.filename("C:\\Users\\ada\\menu.pdf")).isEqualTo("menu.pdf");
        assertThat(UploadedAttachments.filename("/tmp/photo 1.jpg")).isEqualTo("photo 1.jpg");
    }

    @Test
    void fallsBackWhenNoNameIsLeft() {
        assertThat(UploadedAttachments.filename(null)).isEqualTo("attachment");
        assertThat(UploadedAttachments.filename("")).isEqualTo("attachment");
        assertThat(UploadedAttachments.filename("dir/")).isEqualTo("attachment");
        assertThat(UploadedAttachments.filename("..")).isEqualTo("attachment");
    }
}
