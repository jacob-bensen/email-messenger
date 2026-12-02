package com.emailmessenger.web;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.ModelAndView;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Upload-limit and media-type errors are raised before a controller is chosen, so routing decides the shape. */
class RoutingErrorHandlerTest {

    private final RoutingErrorHandler handler = new RoutingErrorHandler();

    @Test
    void anOversizedApiUploadIsTheJsonEnvelope() {
        Object result = handler.uploadTooLarge(
                new MockHttpServletRequest("POST", "/api/v1/conversations/k/messages"), new MockHttpServletResponse());

        assertThat(result).isInstanceOf(ResponseEntity.class);
        ResponseEntity<?> entity = (ResponseEntity<?>) result;
        assertThat(entity.getStatusCode()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
        assertThat(entity.getBody()).asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.MAP)
                .extractingByKey("error")
                .isEqualTo(Map.of("code", "attachments_too_large", "message",
                        "Those attachments are too large to send. Keep each file under 10 MB "
                                + "and the total under 25 MB."));
    }

    @Test
    void anOversizedWebsiteUploadIsTheErrorPage() {
        MockHttpServletResponse response = new MockHttpServletResponse();

        Object result = handler.uploadTooLarge(new MockHttpServletRequest("POST", "/chats/k/send"), response);

        assertThat(result).isInstanceOf(ModelAndView.class);
        assertThat(((ModelAndView) result).getViewName()).isEqualTo("error");
        assertThat(((ModelAndView) result).getModel()).containsEntry("status", 413);
        assertThat(response.getStatus()).isEqualTo(413);
    }

    @Test
    void anUnsupportedApiBodyTypeIs415() {
        Object result = handler.unsupportedMediaType(
                new MockHttpServletRequest("POST", "/api/v1/conversations"), new MockHttpServletResponse());

        assertThat(((ResponseEntity<?>) result).getStatusCode()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
    }
}
