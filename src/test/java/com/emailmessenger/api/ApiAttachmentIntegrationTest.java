package com.emailmessenger.api;

import com.emailmessenger.auth.UserService;
import com.emailmessenger.domain.Attachment;
import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.User;
import com.emailmessenger.email.EmailImportService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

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

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ApiAttachmentIntegrationTest {

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 1, 2, 3};

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired UserService userService;
    @Autowired EmailImportService importService;

    private User owner;
    private String token;

    @BeforeEach
    void setUp() throws Exception {
        owner = userService.register("ada@example.com", "correct-horse", "Ada Lovelace");
        token = login("ada@example.com", "correct-horse");
    }

    @Test
    void listsAttachmentIdsAndServesStoredBytes() throws Exception {
        Message message = importWithAttachments(owner, "ada@example.com", "<a1@acme.com>");
        List<Attachment> attachments = message.getAttachments();
        Attachment png = attachments.get(0);
        Attachment html = attachments.get(1);
        String key = message.getThread().getConversationKey();

        mockMvc.perform(get("/api/v1/conversations/" + key).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.runs[0].messages[0].attachments[0].id").value(png.getId()))
                .andExpect(jsonPath("$.runs[0].messages[0].attachments[0].filename").value("photo é.png"))
                .andExpect(jsonPath("$.runs[0].messages[0].attachments[0].sizeBytes").value(PNG.length))
                .andExpect(jsonPath("$.runs[0].messages[0].attachments[0].downloadable").value(true))
                .andExpect(jsonPath("$.runs[0].messages[0].attachments[0].inline").value(true))
                .andExpect(jsonPath("$.runs[0].messages[0].attachments[1].downloadable").value(true))
                .andExpect(jsonPath("$.runs[0].messages[0].attachments[1].inline").value(false));

        mockMvc.perform(get("/api/v1/attachments/" + png.getId()).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(content().contentType("image/png"))
                .andExpect(content().bytes(PNG))
                .andExpect(header().string("Content-Disposition",
                        "inline; filename=\"photo _.png\"; filename*=UTF-8''photo%20%C3%A9.png"))
                .andExpect(header().string("Content-Security-Policy", "sandbox"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"));

        // Active content never goes out as itself.
        mockMvc.perform(get("/api/v1/attachments/" + html.getId()).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/octet-stream"))
                .andExpect(header().string("Content-Disposition",
                        "attachment; filename=\"page.html\"; filename*=UTF-8''page.html"));
    }

    @Test
    void anotherUsersAttachmentIsNotFound() throws Exception {
        User other = userService.register("cy@example.com", "correct-horse", "Cy");
        Message theirs = importWithAttachments(other, "cy@example.com", "<c1@acme.com>");
        long id = theirs.getAttachments().get(0).getId();

        mockMvc.perform(get("/api/v1/attachments/" + id).header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("not_found"));
        mockMvc.perform(get("/api/v1/attachments/abc").header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("validation_failed"));
        mockMvc.perform(get("/api/v1/attachments/" + id))
                .andExpect(status().isUnauthorized());

        // The website route applies the same ownership rule.
        mockMvc.perform(get("/attachments/" + id).with(user("ada@example.com")))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/attachments/" + id).with(user("cy@example.com")))
                .andExpect(status().isOk())
                .andExpect(content().bytes(PNG));
    }

    private Message importWithAttachments(User to, String toAddress, String messageId) throws Exception {
        MimeMessage mail = new MimeMessage(Session.getInstance(new Properties())) {
            @Override
            protected void updateMessageID() throws jakarta.mail.MessagingException {
                setHeader("Message-ID", messageId);
            }
        };
        mail.setFrom(new InternetAddress("bob@acme.com", "Bob"));
        mail.setRecipients(jakarta.mail.Message.RecipientType.TO, toAddress);
        mail.setSubject("Photos");
        mail.setSentDate(new Date());
        var body = new MimeBodyPart();
        body.setText("Here you go");
        var image = new MimeBodyPart();
        image.setDataHandler(new jakarta.activation.DataHandler(
                new jakarta.mail.util.ByteArrayDataSource(PNG, "image/png")));
        image.setFileName(jakarta.mail.internet.MimeUtility.encodeText("photo é.png", "UTF-8", null));
        image.setDisposition(MimeBodyPart.ATTACHMENT);
        var page = new MimeBodyPart();
        page.setContent("<script>alert(1)</script>", "text/html");
        page.setFileName("page.html");
        page.setDisposition(MimeBodyPart.ATTACHMENT);
        mail.setContent(new MimeMultipart(body, image, page));
        mail.saveChanges();
        // Round-trip through bytes so the parser sees a message as IMAP delivers it.
        var raw = new java.io.ByteArrayOutputStream();
        mail.writeTo(raw);
        MimeMessage parsed = new MimeMessage(Session.getInstance(new Properties()),
                new java.io.ByteArrayInputStream(raw.toByteArray()));
        return importService.importMessage(parsed, to).orElseThrow();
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
