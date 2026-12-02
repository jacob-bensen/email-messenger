package com.emailmessenger.web;

import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.ModelAndView;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** An oversized upload is rejected before any handler exists, so the path picks the error shape. */
class RoutingErrorHandlerTest {

    private final RoutingErrorHandler handler = new RoutingErrorHandler();

    @Test
    void anOversizedApiUploadGetsTheJsonEnvelope() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/conversations");
        Object result = handler.uploadTooLarge(request, new MockHttpServletResponse());

        assertThat(result).isInstanceOfSatisfying(ResponseEntity.class, entity -> {
            assertThat(entity.getStatusCode().value()).isEqualTo(413);
            assertThat(entity.getBody()).isEqualTo(Map.of("error", Map.of("code", "payload_too_large",
                    "message", ((Map<?, ?>) ((Map<?, ?>) entity.getBody()).get("error")).get("message"))));
        });
    }

    @Test
    void anOversizedWebsiteUploadRendersTheErrorPage() {
        MockHttpServletResponse response = new MockHttpServletResponse();
        Object result = handler.uploadTooLarge(new MockHttpServletRequest("POST", "/chats/abc/send"), response);

        assertThat(response.getStatus()).isEqualTo(413);
        assertThat(result).isInstanceOfSatisfying(ModelAndView.class, page -> {
            assertThat(page.getViewName()).isEqualTo("error");
            assertThat(page.getModel()).containsEntry("status", 413);
        });
    }
}
