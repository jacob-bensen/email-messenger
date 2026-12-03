package com.emailmessenger.web;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.ModelAndView;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class RoutingErrorHandlerTest {

    private final RoutingErrorHandler handler = new RoutingErrorHandler();

    @Test
    void anOversizedApiUploadIsAJson413() {
        Object result = handler.uploadTooLarge(
                new MockHttpServletRequest("POST", "/api/v1/conversations/k/messages"),
                new MockHttpServletResponse());

        assertThat(result).isInstanceOf(ResponseEntity.class);
        ResponseEntity<?> entity = (ResponseEntity<?>) result;
        assertThat(entity.getStatusCode()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
        assertThat(((Map<?, ?>) entity.getBody()).get("error"))
                .isEqualTo(Map.of("code", "payload_too_large", "message",
                        "Those attachments are too large to send. Keep each file under 10 MB and the total under 25 MB."));
    }

    @Test
    void anOversizedWebsiteUploadIsTheHtmlErrorPage() {
        MockHttpServletResponse response = new MockHttpServletResponse();
        Object result = handler.uploadTooLarge(new MockHttpServletRequest("POST", "/chats/k/send"), response);

        assertThat(result).isInstanceOf(ModelAndView.class);
        assertThat(((ModelAndView) result).getViewName()).isEqualTo("error");
        assertThat(response.getStatus()).isEqualTo(413);
    }
}
