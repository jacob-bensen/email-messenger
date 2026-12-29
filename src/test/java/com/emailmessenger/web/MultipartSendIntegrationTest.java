package com.emailmessenger.web;

import com.emailmessenger.auth.UserService;
import com.emailmessenger.service.OutgoingAttachment;
import com.emailmessenger.service.ReplyService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * docs/API.md §5.8.2 over a real servlet container: MockMvc neither enforces the multipart
 * limits (oversized uploads are rejected while the request is parsed, before any controller
 * runs) nor parses the wire format the mobile client sends.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                // Its own database: nothing here rolls back, and the default one is shared.
                "spring.datasource.url=jdbc:h2:mem:multipart-send;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
                "spring.servlet.multipart.max-file-size=1KB",
                "spring.servlet.multipart.max-request-size=4KB"})
class MultipartSendIntegrationTest {

    private static final String BOUNDARY = "limit-test-boundary";

    @LocalServerPort int port;
    @Autowired UserService userService;
    @MockitoBean ReplyService replyService;

    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void anOversizedApiUploadIsAttachmentsTooLargeInTheJsonEnvelope() throws Exception {
        HttpResponse<String> response = post(token("limits@example.com"), body("x".repeat(2048)));

        assertThat(response.statusCode()).isEqualTo(413);
        assertThat(response.body()).contains("\"code\":\"attachments_too_large\"");
        verifyNoInteractions(replyService);
    }

    /** The shape the mobile client's {@code http.MultipartRequest} produces. */
    @Test
    void aJsonRequestPartWithoutAFilenameAndAFilePartSend() throws Exception {
        HttpResponse<String> response = post(token("wire@example.com"), body("hello"));

        assertThat(response.statusCode()).isEqualTo(201);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<OutgoingAttachment>> files = ArgumentCaptor.forClass(List.class);
        verify(replyService).sendNewEmail(eq("(no subject)"), eq("hi"), files.capture(),
                eq(List.of("bob@acme.com")), eq("wire@example.com"), anyString());
        assertThat(files.getValue()).singleElement().satisfies(file -> {
            assertThat(file.filename()).isEqualTo("big.bin");
            assertThat(file.contentType()).isEqualTo("application/octet-stream");
            assertThat(new String(file.content(), StandardCharsets.UTF_8)).isEqualTo("hello");
        });
    }

    private String token(String email) throws Exception {
        userService.register(email, "correct-horse", "Wire");
        HttpResponse<String> login = http.send(HttpRequest.newBuilder(uri("/api/v1/auth/login"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"email\":\"" + email + "\",\"password\":\"correct-horse\"}"))
                .build(), HttpResponse.BodyHandlers.ofString());
        return login.body().replaceAll(".*\"token\"\\s*:\\s*\"([^\"]+)\".*", "$1");
    }

    private HttpResponse<String> post(String token, String body) throws Exception {
        return http.send(HttpRequest.newBuilder(uri("/api/v1/conversations"))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "multipart/form-data; boundary=" + BOUNDARY)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private static String body(String fileContent) {
        String crlf = "\r\n";
        return "--" + BOUNDARY + crlf
                + "Content-Disposition: form-data; name=\"request\"" + crlf
                + "Content-Type: application/json; charset=utf-8" + crlf + crlf
                + "{\"to\":[\"bob@acme.com\"],\"body\":\"hi\"}" + crlf
                + "--" + BOUNDARY + crlf
                + "Content-Disposition: form-data; name=\"attachments\"; filename=\"big.bin\"" + crlf
                + "Content-Type: application/octet-stream" + crlf + crlf
                + fileContent + crlf
                + "--" + BOUNDARY + "--" + crlf;
    }
}
