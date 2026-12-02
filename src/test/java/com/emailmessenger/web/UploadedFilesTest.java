package com.emailmessenger.web;

import com.emailmessenger.service.OutgoingAttachment;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class UploadedFilesTest {

    @Test
    void keepsOnlyTheLastPathSegmentOfAFilename() {
        assertThat(UploadedFiles.filename("C:\\Users\\ada\\menu.pdf")).isEqualTo("menu.pdf");
        assertThat(UploadedFiles.filename("../../etc/passwd")).isEqualTo("passwd");
        assertThat(UploadedFiles.filename("photo.jpg")).isEqualTo("photo.jpg");
        assertThat(UploadedFiles.filename(null)).isEqualTo("attachment");
        assertThat(UploadedFiles.filename("  ")).isEqualTo("attachment");
        assertThat(UploadedFiles.filename("dir/")).isEqualTo("attachment");
    }

    @Test
    void guessesTheTypeFromTheExtensionOnlyWhenNoneWasGiven() {
        assertThat(UploadedFiles.contentType("image/png", "a.pdf")).isEqualTo("image/png");
        assertThat(UploadedFiles.contentType(null, "a.pdf")).isEqualTo("application/pdf");
        assertThat(UploadedFiles.contentType("application/octet-stream", "a.png")).isEqualTo("image/png");
        assertThat(UploadedFiles.contentType("", "no-extension")).isEqualTo("application/octet-stream");
    }

    @Test
    void skipsEmptyAndMissingParts() {
        List<OutgoingAttachment> out = UploadedFiles.toOutgoing(Arrays.asList(
                new MockMultipartFile("attachments", "", "application/octet-stream", new byte[0]),
                null,
                new MockMultipartFile("attachments", "a.txt", "text/plain", new byte[]{65})));

        assertThat(out).extracting(OutgoingAttachment::filename).containsExactly("a.txt");
        assertThat(UploadedFiles.toOutgoing(null)).isEmpty();
    }
}
