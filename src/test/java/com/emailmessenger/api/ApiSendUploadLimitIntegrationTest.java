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
 * docs/API.md §5.8.2 size caps. MockMvc does not enforce {@code spring.servlet.multipart}, so this
 * goes through the real servlet container.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ApiSendUploadLimitIntegrationTest {

    @LocalServerPort int port;
    @Autowired UserService userService;
    @Autowired ObjectMapper objectMapper;
    @MockitoBean ReplyService replyService;

    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void aFileOverTenMegabytesIsAJson413AndNothingIsSent() throws Exception {
        userService.register("limit@example.com", "correct-horse", "Limit");
        HttpResponse<String> login = http.send(HttpRequest.newBuilder(uri("/api/v1/auth/login"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(
                                "{\"email\":\"limit@example.com\",\"password\":\"correct-horse\"}"))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        String token = objectMapper.readTree(login.body()).get("token").asText();

        String boundary = "limit-boundary";
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"message\"\r\n\r\n"
                + "{\"to\":[\"bob@acme.com\"],\"body\":\"big\"}\r\n").getBytes(StandardCharsets.UTF_8));
        body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"attachments\"; "
                + "filename=\"big.bin\"\r\nContent-Type: application/octet-stream\r\n\r\n")
                .getBytes(StandardCharsets.UTF_8));
        body.write(new byte[10 * 1024 * 1024 + 1]);
        body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));

        HttpResponse<String> response = http.send(HttpRequest.newBuilder(uri("/api/v1/conversations"))
                        .header("Authorization", "Bearer " + token)
                        .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                        .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
                        .build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(413);
        assertThat(objectMapper.readTree(response.body()).at("/error/code").asText())
                .isEqualTo("payload_too_large");
        verifyNoInteractions(replyService);
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }
}
