package com.emailmessenger.web;

import com.emailmessenger.auth.UserService;
import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.User;
import com.emailmessenger.email.EmailImportService;
import com.emailmessenger.service.AttachmentStoreTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AttachmentControllerTest {

    @Autowired MockMvc mockMvc;
    @Autowired UserService userService;
    @Autowired EmailImportService importService;

    @Test
    void ownerDownloadsAndTheChipLinksToIt() throws Exception {
        User owner = userService.register("att-web@example.com", "password1", "Owner");
        userService.register("att-other@example.com", "password1", "Other");
        byte[] bytes = "hello".getBytes();
        Message message = importService.importMessage(
                AttachmentStoreTest.withAttachment("<web-att@x>", "note.txt", "text/plain", bytes), owner)
                .orElseThrow();
        long id = message.getAttachments().get(0).getId();
        String key = message.getThread().getConversationKey();

        mockMvc.perform(get("/attachments/" + id).with(user("att-web@example.com")))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString("attachment")))
                .andExpect(header().string("Content-Security-Policy", "sandbox"))
                .andExpect(content().bytes(bytes));

        mockMvc.perform(get("/chats/" + key).with(user("att-web@example.com")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("href=\"/attachments/" + id + "\"")));

        mockMvc.perform(get("/attachments/" + id).with(user("att-other@example.com")))
                .andExpect(status().isNotFound());
    }
}
