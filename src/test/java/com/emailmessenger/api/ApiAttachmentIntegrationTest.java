package com.emailmessenger.api;

import com.emailmessenger.auth.UserService;
import com.emailmessenger.domain.Attachment;
import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.User;
import com.emailmessenger.email.EmailImportService;
import com.emailmessenger.email.OwnerAddressService;
import com.emailmessenger.service.ConversationKeyService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.activation.DataHandler;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import jakarta.mail.util.ByteArrayDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** docs/API.md §5.25 and the website's /chats/attachments/{id}, through a real import. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ApiAttachmentIntegrationTest {

    private static final byte[] PDF = "%PDF-1.4 menu".getBytes(StandardCharsets.US_ASCII);

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired UserService userService;
    @Autowired EmailImportService importService;
    @Autowired ConversationKeyService keyService;
    @Autowired OwnerAddressService ownerAddressService;

    private User owner;
    private String token;
    private Attachment attachment;

    @BeforeEach
    void setUp() throws Exception {
        owner = userService.register("ada@example.com", "correct-horse", "Ada Lovelace");
        token = login("ada@example.com", "correct-horse");
        Message message = importService.importMessage(withAttachment("ada@example.com"), owner).orElseThrow();
        attachment = message.getAttachments().get(0);
    }

    @Test
    void importStoresTheBytesAndTheTimelineOffersThem() throws Exception {
        assertThat(attachment.isDownloadable()).isTrue();
        assertThat(attachment.getSizeBytes()).isEqualTo(PDF.length);
        String key = keyService.keyFor(List.of("bob@acme.com"), ownerAddressService.addressesFor(owner));

        mockMvc.perform(get("/api/v1/conversations/" + key).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.runs[0].messages[0].attachments[0].id").value(attachment.getId()))
                .andExpect(jsonPath("$.runs[0].messages[0].attachments[0].filename").value("menu.pdf"))
                .andExpect(jsonPath("$.runs[0].messages[0].attachments[0].mimeType").value("application/pdf"))
                .andExpect(jsonPath("$.runs[0].messages[0].attachments[0].sizeBytes").value(PDF.length))
                .andExpect(jsonPath("$.runs[0].messages[0].attachments[0].downloadable").value(true));
    }

    @Test
    void apiDownloadReturnsTheBytesAsAnAttachment() throws Exception {
        mockMvc.perform(get("/api/v1/attachments/" + attachment.getId())
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/pdf"))
                .andExpect(content().bytes(PDF))
                .andExpect(header().string("Content-Disposition",
                        org.hamcrest.Matchers.startsWith("attachment; filename=")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"));
    }

    @Test
    void apiDownloadIsOwnerOnly() throws Exception {
        userService.register("eve@example.com", "correct-horse", "Eve");
        String eve = login("eve@example.com", "correct-horse");

        mockMvc.perform(get("/api/v1/attachments/" + attachment.getId()).header("Authorization", "Bearer " + eve))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("not_found"));
        mockMvc.perform(get("/api/v1/attachments/" + attachment.getId()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/attachments/abc").header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest());
    }

    @Test
    void websiteDownloadServesTheOwnerAndHidesItFromOthers() throws Exception {
        mockMvc.perform(get("/chats/attachments/" + attachment.getId()).with(user("ada@example.com")))
                .andExpect(status().isOk())
                .andExpect(content().bytes(PDF))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"));

        userService.register("eve@example.com", "correct-horse", "Eve");
        mockMvc.perform(get("/chats/attachments/" + attachment.getId()).with(user("eve@example.com")))
                .andExpect(status().isNotFound());
    }

    private String login(String email, String password) throws Exception {
        String json = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ApiDtos.LoginRequest(email, password, null))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(json).get("token").asText();
    }

    private static MimeMessage withAttachment(String to) throws Exception {
        MimeMessage mail = new MimeMessage(Session.getInstance(new Properties()));
        mail.setFrom(new InternetAddress("bob@acme.com", "Bob"));
        mail.setRecipient(jakarta.mail.Message.RecipientType.TO, new InternetAddress(to));
        mail.setSubject("Lunch");
        mail.setSentDate(new Date());
        MimeBodyPart text = new MimeBodyPart();
        text.setText("Menu attached.");
        MimeBodyPart file = new MimeBodyPart();
        file.setDataHandler(new DataHandler(new ByteArrayDataSource(PDF, "application/pdf")));
        file.setFileName("menu.pdf");
        file.setDisposition(jakarta.mail.Part.ATTACHMENT);
        mail.setContent(new MimeMultipart(text, file));
        mail.saveChanges();
        mail.setHeader("Message-ID", "<menu@acme.com>");
        return mail;
    }
}
