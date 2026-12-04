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

class RoutingErrorHandlerTest {

    @RestController
    static class UploadController {
        @PostMapping({"/api/v1/upload", "/chats/upload"})
        void upload() {
            throw new MaxUploadSizeExceededException(25L * 1024 * 1024);
        }
    }

    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new UploadController())
                .setControllerAdvice(new RoutingErrorHandler())
                .build();
    }

    @Test
    void anOversizedApiUploadGetsTheJsonEnvelope() throws Exception {
        mockMvc.perform(post("/api/v1/upload"))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.error.code").value("payload_too_large"));
    }

    @Test
    void anOversizedWebsiteUploadGetsTheErrorPage() throws Exception {
        mockMvc.perform(post("/chats/upload"))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(view().name("error"))
                .andExpect(model().attribute("status", 413));
    }
}
