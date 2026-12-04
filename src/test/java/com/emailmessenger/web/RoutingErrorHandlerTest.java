package com.emailmessenger.web;

import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.ModelAndView;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Oversized uploads fail before a controller is chosen, so the path decides the error shape. */
class RoutingErrorHandlerTest {

    private final RoutingErrorHandler handler = new RoutingErrorHandler();

    @Test
    void anOversizedApiUploadGetsTheJsonEnvelope() {
        Object result = handler.uploadTooLarge(
                new MockHttpServletRequest("POST", "/api/v1/conversations/abc/messages"),
                new MockHttpServletResponse());

        assertThat(result).isInstanceOf(ResponseEntity.class);
        ResponseEntity<?> entity = (ResponseEntity<?>) result;
        assertThat(entity.getStatusCode().value()).isEqualTo(413);
        assertThat(entity.getBody()).isInstanceOfSatisfying(Map.class, body ->
                assertThat(((Map<?, ?>) body.get("error")).get("code")).isEqualTo("attachments_too_large"));
    }

    @Test
    void anOversizedWebsiteUploadRendersTheErrorPage() {
        MockHttpServletResponse response = new MockHttpServletResponse();
        Object result = handler.uploadTooLarge(new MockHttpServletRequest("POST", "/chats/abc/send"), response);

        assertThat(result).isInstanceOf(ModelAndView.class);
        assertThat(((ModelAndView) result).getViewName()).isEqualTo("error");
        assertThat(response.getStatus()).isEqualTo(413);
    }
}
