package com.emailmessenger.api;

import com.emailmessenger.auth.UserService;
import com.emailmessenger.domain.Attachment;
import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.User;
import com.emailmessenger.email.EmailImportService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.activation.DataHandler;
import jakarta.mail.Session;
import jakarta.mail.util.ByteArrayDataSource;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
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

    private static final byte[] PDF = "%PDF-1.4 lunch menu".getBytes(StandardCharsets.US_ASCII);

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired UserService userService;
    @Autowired EmailImportService importService;
    @PersistenceContext EntityManager em;

    private User owner;
    private String token;

    @BeforeEach
    void setUp() throws Exception {
        owner = userService.register("ada@example.com", "correct-horse", "Ada Lovelace");
        token = login("ada@example.com", "correct-horse");
    }

    @Test
    void conversationListsDownloadableAttachmentsAndServesTheirBytes() throws Exception {
        Message message = importWithAttachment("menü.pdf", "application/pdf", PDF);
        Attachment attachment = message.getAttachments().getFirst();
        String key = message.getThread().getConversationKey();
        em.flush();
        em.clear();

        mockMvc.perform(get("/api/v1/conversations/" + key).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.runs[0].messages[0].attachments[0].id").value(attachment.getId()))
                .andExpect(jsonPath("$.runs[0].messages[0].attachments[0].filename").value("menü.pdf"))
                .andExpect(jsonPath("$.runs[0].messages[0].attachments[0].mimeType").value("application/pdf"))
                .andExpect(jsonPath("$.runs[0].messages[0].attachments[0].sizeBytes").value(PDF.length))
                .andExpect(jsonPath("$.runs[0].messages[0].attachments[0].downloadable").value(true));

        mockMvc.perform(get("/api/v1/attachments/" + attachment.getId())
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andExpect(content().bytes(PDF))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Content-Disposition",
                        org.hamcrest.Matchers.startsWith("attachment;")))
                .andExpect(header().string("Content-Disposition",
                        org.hamcrest.Matchers.containsString("filename*=UTF-8''men%C3%BC.pdf")));
    }

    @Test
    void htmlAttachmentsAreServedAsDownloadsNeverInline() throws Exception {
        Message message = importWithAttachment("page.html", "text/html",
                "<script>alert(1)</script>".getBytes(StandardCharsets.UTF_8));
        Long id = message.getAttachments().getFirst().getId();

        mockMvc.perform(get("/api/v1/attachments/" + id).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.startsWith("attachment;")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"));
    }

    @Test
    void anotherUsersAttachmentIsNotFound() throws Exception {
        Long id = importWithAttachment("menu.pdf", "application/pdf", PDF).getAttachments().getFirst().getId();
        userService.register("eve@example.com", "correct-horse", "Eve");
        String eveToken = login("eve@example.com", "correct-horse");

        mockMvc.perform(get("/api/v1/attachments/" + id).header("Authorization", "Bearer " + eveToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("not_found"));
        mockMvc.perform(get("/api/v1/attachments/999999").header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("not_found"));
        mockMvc.perform(get("/api/v1/attachments/" + id))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void websiteDownloadsTheSameBytesForTheOwnerOnly() throws Exception {
        Long id = importWithAttachment("menu.pdf", "application/pdf", PDF).getAttachments().getFirst().getId();
        userService.register("eve@example.com", "correct-horse", "Eve");

        mockMvc.perform(get("/attachments/" + id).with(user("ada@example.com")))
                .andExpect(status().isOk())
                .andExpect(content().bytes(PDF))
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.startsWith("attachment;")));
        mockMvc.perform(get("/attachments/" + id).with(user("eve@example.com")))
                .andExpect(status().isNotFound());
    }

    @Test
    void filesListsEveryAttachmentOfTheConversationNewestFirst() throws Exception {
        Message older = importWithAttachment("menu.pdf", "application/pdf", PDF,
                new Date(System.currentTimeMillis() - 86_400_000L));
        Message newer = importWithAttachment("map.png", "image/png", new byte[] {1, 2, 3}, new Date());
        String key = older.getThread().getConversationKey();
        assertThat(newer.getThread().getConversationKey()).isEqualTo(key);
        em.flush();
        em.clear();

        mockMvc.perform(get("/api/v1/conversations/" + key + "/files").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.key").value(key))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].filename").value("map.png"))
                .andExpect(jsonPath("$.items[0].mimeType").value("image/png"))
                .andExpect(jsonPath("$.items[0].sizeBytes").value(3))
                .andExpect(jsonPath("$.items[0].downloadable").value(true))
                .andExpect(jsonPath("$.items[0].messageId").value(newer.getId()))
                .andExpect(jsonPath("$.items[0].outbound").value(false))
                .andExpect(jsonPath("$.items[0].sender.email").value("bob@acme.com"))
                .andExpect(jsonPath("$.items[0].sender.displayName").value("Bob"))
                .andExpect(jsonPath("$.items[0].sender.initials").isString())
                .andExpect(jsonPath("$.items[0].sentAt").isString())
                .andExpect(jsonPath("$.items[1].filename").value("menu.pdf"))
                .andExpect(jsonPath("$.items[1].id").value(older.getAttachments().getFirst().getId()));
    }

    @Test
    void filesOfAnUnknownOrForeignConversationIsNotFound() throws Exception {
        String key = importWithAttachment("menu.pdf", "application/pdf", PDF).getThread().getConversationKey();
        userService.register("eve@example.com", "correct-horse", "Eve");
        String eveToken = login("eve@example.com", "correct-horse");

        mockMvc.perform(get("/api/v1/conversations/" + key + "/files")
                        .header("Authorization", "Bearer " + eveToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("not_found"));
        mockMvc.perform(get("/api/v1/conversations/nope/files").header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/conversations/" + key + "/files?mailboxId=999999")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/conversations/" + key + "/files"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void websiteChatPaneListsSharedFiles() throws Exception {
        Message message = importWithAttachment("menu.pdf", "application/pdf", PDF);
        String key = message.getThread().getConversationKey();
        Long id = message.getAttachments().getFirst().getId();
        em.flush();
        em.clear();

        mockMvc.perform(get("/chats/" + key + "/pane").with(user("ada@example.com")))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Shared files")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "class=\"files-item-name\" href=\"/attachments/" + id + "\"")));
    }

    private String login(String email, String password) throws Exception {
        String json = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ApiDtos.LoginRequest(email, password, null))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(json).get("token").asText();
    }

    private Message importWithAttachment(String filename, String mimeType, byte[] bytes) throws Exception {
        return importWithAttachment(filename, mimeType, bytes, new Date());
    }

    private Message importWithAttachment(String filename, String mimeType, byte[] bytes, Date sent)
            throws Exception {
        MimeMessage mail = new MimeMessage(Session.getInstance(new Properties()));
        mail.setHeader("Message-ID", "<" + filename + "@acme.com>");
        mail.setSubject("Lunch");
        mail.setFrom(new InternetAddress("bob@acme.com", "Bob"));
        mail.setRecipients(jakarta.mail.Message.RecipientType.TO, InternetAddress.parse("ada@example.com"));
        MimeBodyPart text = new MimeBodyPart();
        text.setText("Menu attached.");
        MimeBodyPart file = new MimeBodyPart();
        file.setDataHandler(new DataHandler(new ByteArrayDataSource(bytes, mimeType)));
        file.setFileName(filename);
        file.setDisposition(MimeBodyPart.ATTACHMENT);
        mail.setContent(new MimeMultipart(text, file));
        mail.setSentDate(sent);
        mail.saveChanges();
        return importService.importMessage(mail, owner).orElseThrow();
    }
}
