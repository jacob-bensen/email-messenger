package com.emailmessenger.api;

import com.emailmessenger.auth.UserService;
import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.User;
import com.emailmessenger.email.EmailImportService;
import com.emailmessenger.service.AttachmentStoreTest;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ApiAttachmentIntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired UserService userService;
    @Autowired EmailImportService importService;

    @Test
    void downloadsAStoredAttachmentListedOnTheTimeline() throws Exception {
        User owner = userService.register("ada@example.com", "correct-horse", "Ada");
        byte[] pdf = "%PDF-1.4 fake".getBytes();
        Message message = importService.importMessage(
                AttachmentStoreTest.withAttachment("<api-att@x>", "menü.pdf", "application/pdf", pdf), owner)
                .orElseThrow();
        long id = message.getAttachments().get(0).getId();
        String key = message.getThread().getConversationKey();
        String token = login("ada@example.com", "correct-horse");

        mockMvc.perform(get("/api/v1/conversations/" + key).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.runs[0].messages[0].attachments[0].id").value(id))
                .andExpect(jsonPath("$.runs[0].messages[0].attachments[0].filename").value("menü.pdf"))
                .andExpect(jsonPath("$.runs[0].messages[0].attachments[0].sizeBytes").value(pdf.length))
                .andExpect(jsonPath("$.runs[0].messages[0].attachments[0].downloadable").value(true));

        mockMvc.perform(get("/api/v1/attachments/" + id).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/pdf"))
                .andExpect(header().string("Content-Disposition", containsString("attachment")))
                .andExpect(header().string("Content-Disposition", containsString("filename*=UTF-8''men%C3%BC.pdf")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Content-Security-Policy", "sandbox"))
                .andExpect(content().bytes(pdf));
    }

    @Test
    void anotherUsersAttachmentIsNotFound() throws Exception {
        User owner = userService.register("ada@example.com", "correct-horse", "Ada");
        userService.register("eve@example.com", "correct-horse", "Eve");
        Message message = importService.importMessage(
                AttachmentStoreTest.withAttachment("<api-att2@x>", "a.txt", "text/plain", "hi".getBytes()), owner)
                .orElseThrow();
        long id = message.getAttachments().get(0).getId();
        String token = login("eve@example.com", "correct-horse");

        mockMvc.perform(get("/api/v1/attachments/" + id).header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("not_found"));
        mockMvc.perform(get("/api/v1/attachments/abc").header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/attachments/" + id))
                .andExpect(status().isUnauthorized());
    }

    private String login(String email, String password) throws Exception {
        String json = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ApiDtos.LoginRequest(email, password, null))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(json).get("token").asText();
    }
}
