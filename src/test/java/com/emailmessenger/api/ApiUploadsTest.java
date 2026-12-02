package com.emailmessenger.api;

import com.emailmessenger.service.OutgoingAttachment;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ApiUploadsTest {

    @Test
    void filenameKeepsOnlyTheLastPathSegment() {
        assertThat(ApiUploads.filename("/tmp/a/menu.pdf")).isEqualTo("menu.pdf");
        assertThat(ApiUploads.filename("C:\\x\\menu.pdf")).isEqualTo("menu.pdf");
        assertThat(ApiUploads.filename("menü.pdf")).isEqualTo("menü.pdf");
        assertThat(ApiUploads.filename("dir/")).isEqualTo("attachment");
        assertThat(ApiUploads.filename(null)).isEqualTo("attachment");
    }

    @Test
    void theTotalSizeIsCapped() {
        byte[] nineMb = new byte[9 * 1024 * 1024];
        List<MultipartFile> files = List.of(
                new MockMultipartFile("attachments", "a", null, nineMb),
                new MockMultipartFile("attachments", "b", null, nineMb),
                new MockMultipartFile("attachments", "c", null, nineMb));
        assertThatThrownBy(() -> ApiUploads.toAttachments(files))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("payload_too_large"));
    }

    @Test
    void theFingerprintChangesWithTheBytesAndIsNullWithoutFiles() {
        String one = ApiUploads.fingerprint(List.of(new OutgoingAttachment("a", "text/plain", new byte[]{1})));
        String same = ApiUploads.fingerprint(List.of(new OutgoingAttachment("a", "text/plain", new byte[]{1})));
        String other = ApiUploads.fingerprint(List.of(new OutgoingAttachment("a", "text/plain", new byte[]{2})));
        assertThat(one).isEqualTo(same).isNotEqualTo(other);
        assertThat(ApiUploads.fingerprint(List.of())).isNull();
    }
}
