package com.emailmessenger.web;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.ModelAndView;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Multipart limits are enforced by the servlet container, which MockMvc does not emulate. */
class RoutingErrorHandlerTest {

    private final RoutingErrorHandler handler = new RoutingErrorHandler();

    @Test
    void anOversizedApiUploadIsA413JsonEnvelope() {
        Object result = handler.uploadTooLarge(
                new MockHttpServletRequest("POST", "/api/v1/conversations/k/messages"), new MockHttpServletResponse());

        assertThat(result).isInstanceOf(ResponseEntity.class);
        ResponseEntity<?> entity = (ResponseEntity<?>) result;
        assertThat(entity.getStatusCode()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
        Map<?, ?> error = (Map<?, ?>) ((Map<?, ?>) entity.getBody()).get("error");
        assertThat(error.get("code")).isEqualTo("payload_too_large");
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
