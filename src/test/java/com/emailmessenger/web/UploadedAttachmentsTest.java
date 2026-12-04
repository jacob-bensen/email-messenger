package com.emailmessenger.web;

import com.emailmessenger.service.OutgoingAttachment;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.util.unit.DataSize;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.ModelAndView;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UploadedAttachmentsTest {

    private final UploadedAttachments uploads = new UploadedAttachments(DataSize.ofBytes(10), DataSize.ofBytes(15));

    @Test
    void keepsOrderSkipsEmptyPartsAndStripsPaths() {
        List<OutgoingAttachment> files = uploads.of(new MultipartFile[] {
                new MockMultipartFile("attachments", "C:\\Users\\ada\\a.txt", "text/plain", new byte[] {1}),
                new MockMultipartFile("attachments", "", "application/octet-stream", new byte[0]),
                new MockMultipartFile("attachments", "../b.png", "image/png", new byte[] {2, 3}),
                new MockMultipartFile("attachments", null, null, new byte[] {4})});

        assertThat(files).extracting(OutgoingAttachment::filename).containsExactly("a.txt", "b.png", "attachment");
        assertThat(files.get(1).content()).containsExactly(2, 3);
        assertThat(uploads.of(null)).isEmpty();
    }

    @Test
    void enforcesThePerFileAndTotalCaps() {
        assertThatThrownBy(() -> uploads.of(new MultipartFile[] {
                new MockMultipartFile("attachments", "big", null, new byte[11])}))
                .isInstanceOf(MaxUploadSizeExceededException.class);
        assertThatThrownBy(() -> uploads.of(new MultipartFile[] {
                new MockMultipartFile("attachments", "one", null, new byte[10]),
                new MockMultipartFile("attachments", "two", null, new byte[6])}))
                .isInstanceOf(MaxUploadSizeExceededException.class);
        assertThat(uploads.of(new MultipartFile[] {
                new MockMultipartFile("attachments", "one", null, new byte[10]),
                new MockMultipartFile("attachments", "two", null, new byte[5])})).hasSize(2);
    }

    /** The container refuses an oversized upload before any controller runs (docs/API.md §5.8.2). */
    @Test
    void aContainerRefusalIsJsonForTheApiAndAPageForTheWebsite() {
        RoutingErrorHandler handler = new RoutingErrorHandler();
        MockHttpServletResponse response = new MockHttpServletResponse();

        Object api = handler.attachmentTooLarge(new MockHttpServletRequest("POST", "/api/v1/conversations"), response);
        assertThat(api).isInstanceOfSatisfying(ResponseEntity.class, entity -> {
            assertThat(entity.getStatusCode().value()).isEqualTo(413);
            assertThat(entity.getBody()).isEqualTo(Map.of("error", Map.of(
                    "code", "attachment_too_large", "message", UploadedAttachments.TOO_LARGE_MESSAGE)));
        });

        Object web = handler.attachmentTooLarge(new MockHttpServletRequest("POST", "/chats/new"), response);
        assertThat(web).isInstanceOfSatisfying(ModelAndView.class,
                page -> assertThat(page.getViewName()).isEqualTo("error"));
        assertThat(response.getStatus()).isEqualTo(413);
    }
}
