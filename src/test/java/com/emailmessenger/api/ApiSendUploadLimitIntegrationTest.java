package com.emailmessenger.api;

import com.emailmessenger.auth.UserService;
import com.emailmessenger.service.ReplyService;
import com.fasterxml.jackson.databind.JsonNode;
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
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * docs/API.md §5.8.2 upload limits. MockMvc never parses multipart bodies, so this runs a real
 * Tomcat (on its own H2 database, since it commits) to see the limit answered as JSON.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:upload-limits;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE")
class ApiSendUploadLimitIntegrationTest {

    private static final String BOUNDARY = "limit-test-boundary";

    @LocalServerPort int port;
    @Autowired UserService userService;
    @Autowired ObjectMapper objectMapper;
    @MockitoBean ReplyService replyService;

    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void aFileOverTenMegabytesIsAttachmentTooLargeAndNothingIsSent() throws Exception {
        userService.register("limits@example.com", "correct-horse", "Limits");
        HttpResponse<String> login = http.send(HttpRequest.newBuilder(uri("/api/v1/auth/login"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(
                                "{\"email\":\"limits@example.com\",\"password\":\"correct-horse\"}"))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        String token = objectMapper.readTree(login.body()).get("token").asText();

        byte[] big = new byte[10 * 1024 * 1024 + 1];
        Arrays.fill(big, (byte) 'x');
        HttpResponse<String> response = http.send(HttpRequest.newBuilder(uri("/api/v1/conversations"))
                        .header("Authorization", "Bearer " + token)
                        .header("Content-Type", "multipart/form-data; boundary=" + BOUNDARY)
                        .POST(HttpRequest.BodyPublishers.ofByteArray(multipart(big)))
                        .build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(413);
        JsonNode error = objectMapper.readTree(response.body()).get("error");
        assertThat(error.get("code").asText()).isEqualTo("attachment_too_large");
        verifyNoInteractions(replyService);
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private static byte[] multipart(byte[] file) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(("--" + BOUNDARY + "\r\n"
                + "Content-Disposition: form-data; name=\"request\"\r\n"
                + "Content-Type: application/json\r\n\r\n"
                + "{\"to\":[\"bob@acme.com\"],\"body\":\"big\"}\r\n"
                + "--" + BOUNDARY + "\r\n"
                + "Content-Disposition: form-data; name=\"attachments\"; filename=\"big.bin\"\r\n"
                + "Content-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        out.writeBytes(file);
        out.writeBytes(("\r\n--" + BOUNDARY + "--\r\n").getBytes(StandardCharsets.UTF_8));
        return out.toByteArray();
    }
}
