package com.emailmessenger.api;

import com.emailmessenger.auth.UserService;
import com.emailmessenger.service.ReplyService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * docs/API.md §5.8.2 size limits, which only a real servlet container enforces (MockMvc does
 * not). Its own in-memory database, since the server commits outside any test transaction.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.servlet.multipart.max-file-size=1KB",
        "spring.datasource.url=jdbc:h2:mem:uploadlimits;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE"})
class ApiUploadLimitIntegrationTest {

    private static final String BOUNDARY = "limit-test-boundary";

    @LocalServerPort int port;
    @Autowired UserService userService;
    @Autowired ObjectMapper objectMapper;
    @MockitoBean ReplyService replyService;

    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void anOversizedAttachmentIsA413InTheJsonEnvelope() throws Exception {
        userService.register("big@example.com", "correct-horse", "Big Files");
        HttpResponse<String> login = http.send(HttpRequest.newBuilder(uri("/api/v1/auth/login"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"email\":\"big@example.com\",\"password\":\"correct-horse\"}"))
                .build(), HttpResponse.BodyHandlers.ofString());
        String token = objectMapper.readTree(login.body()).get("token").asText();

        HttpResponse<String> response = http.send(HttpRequest.newBuilder(uri("/api/v1/conversations"))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "multipart/form-data; boundary=" + BOUNDARY)
                .POST(HttpRequest.BodyPublishers.ofByteArray(multipartBody(new byte[2048])))
                .build(), HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(413);
        assertThat(objectMapper.readTree(response.body()).at("/error/code").asText())
                .isEqualTo("attachment_too_large");
        verifyNoInteractions(replyService);
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private static byte[] multipartBody(byte[] file) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        write(out, "--" + BOUNDARY + "\r\n"
                + "Content-Disposition: form-data; name=\"request\"\r\n"
                + "Content-Type: application/json\r\n\r\n"
                + "{\"to\":[\"bob@acme.com\"],\"body\":\"big\"}\r\n"
                + "--" + BOUNDARY + "\r\n"
                + "Content-Disposition: form-data; name=\"attachments\"; filename=\"big.bin\"\r\n"
                + "Content-Type: application/octet-stream\r\n\r\n");
        out.writeBytes(file);
        write(out, "\r\n--" + BOUNDARY + "--\r\n");
        return out.toByteArray();
    }

    private static void write(ByteArrayOutputStream out, String s) {
        out.writeBytes(s.getBytes(StandardCharsets.US_ASCII));
    }
}
