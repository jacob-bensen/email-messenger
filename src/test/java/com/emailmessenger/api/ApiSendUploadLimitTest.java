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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * docs/API.md §5.8.2 size limit, through real Tomcat: MockMvc never parses multipart bodies,
 * so only a running server shows the oversized file reaching {@link ApiExceptionHandler}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ApiSendUploadLimitTest {

    @LocalServerPort int port;
    @Autowired UserService userService;
    @Autowired ObjectMapper objectMapper;
    @MockitoBean ReplyService replyService;

    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void aFileOverTenMegabytesIsAttachmentTooLargeAndNothingIsSent() throws Exception {
        String email = "upload-" + UUID.randomUUID() + "@example.com";
        userService.register(email, "correct-horse", "Uploader");
        HttpResponse<String> login = http.send(HttpRequest.newBuilder(uri("/api/v1/auth/login"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(
                        new ApiDtos.LoginRequest(email, "correct-horse", null))))
                .build(), HttpResponse.BodyHandlers.ofString());
        String token = objectMapper.readTree(login.body()).get("token").asText();

        String boundary = "b" + UUID.randomUUID();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        part(body, boundary, "request", null, "application/json",
                "{\"to\":[\"cy@acme.com\"],\"body\":\"big\"}".getBytes(StandardCharsets.UTF_8));
        part(body, boundary, "attachments", "big.bin", "application/octet-stream",
                new byte[10 * 1024 * 1024 + 512 * 1024]);
        body.write(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));

        HttpResponse<String> response = http.send(HttpRequest.newBuilder(uri("/api/v1/conversations"))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
                .build(), HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(413);
        assertThat(objectMapper.readTree(response.body()).at("/error/code").asText())
                .isEqualTo("attachment_too_large");
        verifyNoInteractions(replyService);
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private static void part(ByteArrayOutputStream out, String boundary, String name, String filename,
                             String contentType, byte[] content) throws Exception {
        String disposition = "form-data; name=\"" + name + "\""
                + (filename == null ? "" : "; filename=\"" + filename + "\"");
        out.write(("--" + boundary + "\r\nContent-Disposition: " + disposition + "\r\nContent-Type: "
                + contentType + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        out.write(content);
        out.write("\r\n".getBytes(StandardCharsets.UTF_8));
    }
}
