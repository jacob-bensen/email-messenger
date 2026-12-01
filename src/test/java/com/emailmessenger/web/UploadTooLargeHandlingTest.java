package com.emailmessenger.web;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * The servlet's multipart limits trip before a handler is chosen, so {@link GlobalExceptionHandler}
 * answers for the API too (docs/API.md §5.8.2). MockMvc's multipart skips those limits, hence a
 * controller that throws the exception itself.
 */
class UploadTooLargeHandlingTest {

    @RestController
    static class Uploads {
        @PostMapping({"/api/v1/conversations", "/chats/new"})
        void upload() {
            throw new MaxUploadSizeExceededException(25L * 1024 * 1024);
        }
    }

    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new Uploads())
            .setControllerAdvice(new GlobalExceptionHandler())
            .build();

    @Test
    void apiRequestsGetTheJsonEnvelope() throws Exception {
        mockMvc.perform(post("/api/v1/conversations"))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(content().contentTypeCompatibleWith("application/json"))
                .andExpect(jsonPath("$.error.code").value("attachments_too_large"));
    }

    @Test
    void websiteRequestsGetTheErrorPage() throws Exception {
        mockMvc.perform(post("/chats/new"))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(view().name("error"));
    }
}
