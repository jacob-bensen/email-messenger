package com.emailmessenger.api;

import com.emailmessenger.service.ReplyService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.emailmessenger.auth.UserService;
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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * docs/API.md §5.8.2 size caps. MockMvc does not enforce multipart limits, so this goes through
 * the real servlet container, where the upload is rejected before any controller runs.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ApiUploadLimitIntegrationTest {

    @LocalServerPort int port;
    @Autowired UserService userService;
    @Autowired ObjectMapper objectMapper;
    @MockitoBean ReplyService replyService;

    private final HttpClient http = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).build();

    @Test
    void aFileOverTenMegabytesIsPayloadTooLargeAndNothingIsSent() throws Exception {
        String email = "upload-" + UUID.randomUUID() + "@example.com";
        userService.register(email, "correct-horse", "Uploader");
        String token = login(email);

        String boundary = "Bnd" + UUID.randomUUID();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        part(body, boundary, "Content-Disposition: form-data; name=\"message\"\r\n"
                + "Content-Type: application/json\r\n\r\n", "{\"to\":[\"bob@acme.com\"],\"body\":\"big\"}".getBytes());
        part(body, boundary, "Content-Disposition: form-data; name=\"files\"; filename=\"big.bin\"\r\n"
                + "Content-Type: application/octet-stream\r\n\r\n", new byte[10 * 1024 * 1024 + 1]);
        body.write(("--" + boundary + "--\r\n").getBytes(StandardCharsets.US_ASCII));

        HttpResponse<String> response = http.send(HttpRequest.newBuilder(uri("/api/v1/conversations"))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
                .build(), HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(413);
        assertThat(objectMapper.readTree(response.body()).at("/error/code").asText()).isEqualTo("payload_too_large");
        verifyNoInteractions(replyService);
    }

    private String login(String email) throws Exception {
        HttpResponse<String> response = http.send(HttpRequest.newBuilder(uri("/api/v1/auth/login"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"email\":\"" + email + "\",\"password\":\"correct-horse\"}"))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode json = objectMapper.readTree(response.body());
        return json.get("token").asText();
    }

    private static void part(ByteArrayOutputStream out, String boundary, String headers, byte[] content)
            throws Exception {
        out.write(("--" + boundary + "\r\n" + headers).getBytes(StandardCharsets.US_ASCII));
        out.write(content);
        out.write("\r\n".getBytes(StandardCharsets.US_ASCII));
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }
}
