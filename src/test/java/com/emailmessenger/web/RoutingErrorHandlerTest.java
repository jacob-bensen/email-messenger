package com.emailmessenger.web;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/** An oversized upload is rejected by the servlet before routing, so the answer is chosen by path. */
class RoutingErrorHandlerTest {

    @RestController
    static class OversizedUploads {
        @PostMapping({"/api/v1/conversations", "/chats/new"})
        void upload() {
            throw new MaxUploadSizeExceededException(25L * 1024 * 1024);
        }
    }

    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new OversizedUploads())
                .setControllerAdvice(new RoutingErrorHandler())
                .build();
    }

    @Test
    void anApiUploadThatIsTooLargeGetsTheJsonEnvelope() throws Exception {
        mockMvc.perform(post("/api/v1/conversations"))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.error.code").value("attachment_too_large"));
    }

    @Test
    void aWebsiteUploadThatIsTooLargeGetsTheErrorPage() throws Exception {
        mockMvc.perform(post("/chats/new"))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(view().name("error"))
                .andExpect(model().attribute("status", 413));
    }
}
