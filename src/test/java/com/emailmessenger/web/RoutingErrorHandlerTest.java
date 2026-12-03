package com.emailmessenger.web;

import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.ModelAndView;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class RoutingErrorHandlerTest {

    private final RoutingErrorHandler handler = new RoutingErrorHandler();

    @Test
    void anOversizedApiUploadGetsTheJsonEnvelope() {
        Object result = handler.uploadTooLarge(new MockHttpServletRequest("POST", "/api/v1/conversations"),
                new MockHttpServletResponse());

        ResponseEntity<?> entity = (ResponseEntity<?>) result;
        assertThat(entity.getStatusCode().value()).isEqualTo(413);
        assertThat(((Map<?, ?>) ((Map<?, ?>) entity.getBody()).get("error")).get("code"))
                .isEqualTo("attachments_too_large");
    }

    @Test
    void anOversizedWebsiteUploadGetsTheErrorPage() {
        MockHttpServletResponse response = new MockHttpServletResponse();

        Object result = handler.uploadTooLarge(new MockHttpServletRequest("POST", "/chats/abc/send"), response);

        assertThat(((ModelAndView) result).getViewName()).isEqualTo("error");
        assertThat(response.getStatus()).isEqualTo(413);
    }
}
