package com.emailmessenger.api;

import com.emailmessenger.auth.UserService;
import com.emailmessenger.domain.User;
import com.emailmessenger.email.EmailImportService;
import com.emailmessenger.email.OwnerAddressService;
import com.emailmessenger.service.AttachmentStore;
import com.emailmessenger.service.ConversationKeyService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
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

    private static final byte[] PDF = "%PDF-1.4 tiny menu".getBytes(StandardCharsets.US_ASCII);

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired UserService userService;
    @Autowired EmailImportService importService;
    @Autowired ConversationKeyService keyService;
    @Autowired OwnerAddressService ownerAddressService;

    private User owner;
    private String token;

    @BeforeEach
    void setUp() throws Exception {
        owner = userService.register("ada@example.com", "correct-horse", "Ada Lovelace");
        token = login("ada@example.com", "correct-horse");
    }

    @Test
    void importedAttachmentIsListedAndDownloadable() throws Exception {
        importService.importMessage(mail("menu.pdf", "application/pdf", PDF), owner);
        JsonNode att = firstAttachment();

        assertThat(att.get("filename").asText()).isEqualTo("menu.pdf");
        assertThat(att.get("mimeType").asText()).isEqualTo("application/pdf");
        assertThat(att.get("sizeBytes").asLong()).isEqualTo(PDF.length);
        assertThat(att.get("downloadable").asBoolean()).isTrue();

        mockMvc.perform(get("/api/v1/attachments/" + att.get("id").asLong())
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/pdf"))
                .andExpect(content().bytes(PDF))
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"menu.pdf\"; filename*=UTF-8''menu.pdf"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"));
    }

    @Test
    void websiteServesTheSameBytesToTheSignedInOwner() throws Exception {
        importService.importMessage(mail("menu.pdf", "application/pdf", PDF), owner);
        long id = firstAttachment().get("id").asLong();
        userService.register("eve@example.com", "eve-password", "Eve");

        mockMvc.perform(get("/attachments/" + id).with(user("ada@example.com")))
                .andExpect(status().isOk())
                .andExpect(content().bytes(PDF));
        mockMvc.perform(get("/attachments/" + id).with(user("eve@example.com")))
                .andExpect(status().isNotFound());
    }

    @Test
    void anotherUsersAttachmentIsNotFound() throws Exception {
        importService.importMessage(mail("menu.pdf", "application/pdf", PDF), owner);
        long id = firstAttachment().get("id").asLong();
        userService.register("eve@example.com", "eve-password", "Eve");
        String eve = login("eve@example.com", "eve-password");

        mockMvc.perform(get("/api/v1/attachments/" + id).header("Authorization", "Bearer " + eve))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("not_found"));
        mockMvc.perform(get("/api/v1/attachments/999999").header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/attachments/" + id))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void attachmentOverTheCapIsNameOnly() throws Exception {
        byte[] big = new byte[AttachmentStore.MAX_STORED_BYTES + 1];
        importService.importMessage(mail("video.mp4", "video/mp4", big), owner);
        JsonNode att = firstAttachment();

        assertThat(att.get("downloadable").asBoolean()).isFalse();
        mockMvc.perform(get("/api/v1/attachments/" + att.get("id").asLong())
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound());
    }

    @Test
    void nonAsciiFilenameKeepsAnAsciiFallback() {
        assertThat(new AttachmentStore.Download("Résumé \"v2\".pdf", "application/pdf", PDF)
                .toResponse().getHeaders().getFirst("Content-Disposition"))
                .isEqualTo("attachment; filename=\"R_sum_ _v2_.pdf\"; filename*=UTF-8''R%C3%A9sum%C3%A9%20%22v2%22.pdf");
    }

    @Test
    void unparseableMimeTypeDownloadsAsOctetStream() throws Exception {
        assertThat(new AttachmentStore.Download("x", "not a type", PDF).toResponse().getHeaders().getContentType())
                .isEqualTo(MediaType.APPLICATION_OCTET_STREAM);
        assertThat(new AttachmentStore.Download("x", "image/*", PDF).toResponse().getHeaders().getContentType())
                .isEqualTo(MediaType.APPLICATION_OCTET_STREAM);
    }

    private JsonNode firstAttachment() throws Exception {
        String key = keyService.keyFor(List.of("bob@acme.com"), ownerAddressService.addressesFor(owner));
        String json = mockMvc.perform(get("/api/v1/conversations/" + key)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(json).at("/runs/0/messages/0/attachments/0");
    }

    private MimeMessage mail(String filename, String type, byte[] bytes) throws Exception {
        MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
        MimeMessageHelper helper = new MimeMessageHelper(message, true);
        helper.setFrom("bob@acme.com");
        helper.setTo("ada@example.com");
        helper.setSubject("Lunch");
        helper.setText("See the menu");
        helper.addAttachment(filename, new ByteArrayResource(bytes), type);
        message.saveChanges();
        return message;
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
