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
    void imageAttachmentsArePreviewableWithAServerDrawnThumbnail() throws Exception {
        byte[] jpeg = com.emailmessenger.service.AttachmentThumbnailsTest.image(
                900, 600, java.awt.image.BufferedImage.TYPE_INT_RGB, "jpeg");
        Message message = importWithAttachment("beach.jpg", "image/jpeg", jpeg);
        Long id = message.getAttachments().getFirst().getId();
        String key = message.getThread().getConversationKey();
        Long pdfId = importWithAttachment("menu.pdf", "application/pdf", PDF).getAttachments().getFirst().getId();
        em.flush();
        em.clear();

        mockMvc.perform(get("/api/v1/conversations/" + key + "/shared").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.files[?(@.id == " + id + ")].previewable").value(true))
                .andExpect(jsonPath("$.files[?(@.id == " + pdfId + ")].previewable").value(false));

        byte[] thumb = mockMvc.perform(get("/api/v1/attachments/" + id + "/thumbnail")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_JPEG))
                .andExpect(header().string("Content-Disposition", "inline"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Cache-Control", "max-age=86400, private"))
                .andReturn().getResponse().getContentAsByteArray();
        var image = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(thumb));
        assertThat(image.getWidth()).isEqualTo(320);
        assertThat(image.getHeight()).isEqualTo(213);

        mockMvc.perform(get("/api/v1/attachments/" + pdfId + "/thumbnail").header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("not_found"));
        mockMvc.perform(get("/api/v1/attachments/" + id + "/thumbnail"))
                .andExpect(status().isUnauthorized());

        userService.register("eve@example.com", "correct-horse", "Eve");
        mockMvc.perform(get("/attachments/" + id + "/thumbnail").with(user("ada@example.com")))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_JPEG));
        mockMvc.perform(get("/attachments/" + id + "/thumbnail").with(user("eve@example.com")))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/chats/" + key).with(user("ada@example.com")))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Media (1)")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "/attachments/" + id + "/thumbnail")));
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
        mail.setSentDate(new Date());
        mail.saveChanges();
        return importService.importMessage(mail, owner).orElseThrow();
    }
}
