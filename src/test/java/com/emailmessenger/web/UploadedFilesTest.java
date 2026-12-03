package com.emailmessenger.web;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import static org.assertj.core.api.Assertions.assertThat;

class UploadedFilesTest {

    @Test
    void keepsOnlyTheLastPathSegmentOfTheName() {
        assertThat(UploadedFiles.filename("menu.pdf")).isEqualTo("menu.pdf");
        assertThat(UploadedFiles.filename("../../etc/passwd")).isEqualTo("passwd");
        assertThat(UploadedFiles.filename("C:\\Users\\ada\\menu.pdf")).isEqualTo("menu.pdf");
        assertThat(UploadedFiles.filename(" ")).isEqualTo("attachment");
        assertThat(UploadedFiles.filename("dir/")).isEqualTo("attachment");
        assertThat(UploadedFiles.filename(null)).isEqualTo("attachment");
    }

    @Test
    void skipsEmptyFilesAndKeepsOrder() {
        MultipartFile[] files = {
                new MockMultipartFile("files", "b.txt", "text/plain", "b".getBytes()),
                new MockMultipartFile("files", "empty.txt", "text/plain", new byte[0]),
                null,
                new MockMultipartFile("files", "a.txt", null, "a".getBytes())
        };

        assertThat(UploadedFiles.toOutgoing(files))
                .extracting(f -> f.filename() + ":" + f.contentType())
                .containsExactly("b.txt:text/plain", "a.txt:null");
        assertThat(UploadedFiles.toOutgoing(null)).isEmpty();
    }
}
