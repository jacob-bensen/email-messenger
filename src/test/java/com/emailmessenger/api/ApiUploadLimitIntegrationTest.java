package com.emailmessenger.api;

import com.emailmessenger.auth.UserService;
import com.emailmessenger.service.ReplyService;
import com.emailmessenger.service.OutgoingAttachment;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * docs/API.md §5.8.2 against the real servlet container: MockMvc skips its multipart
 * parser and limits. The limits are shrunk to keep the payload small.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.servlet.multipart.max-file-size=1KB",
        "spring.servlet.multipart.max-request-size=4KB",
        // A real server commits its rows; keep them out of the shared database that
        // other tests count across.
        "spring.datasource.url=jdbc:h2:mem:upload-limit-test;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE"})
class ApiUploadLimitIntegrationTest {

    @LocalServerPort int port;
    @Autowired UserService userService;
    @MockitoBean ReplyService replyService;

    private RestClient http;
    private String token;

    @BeforeEach
    void signIn() {
        // Committed (no test transaction with a real server), so the address is unique per run.
        String email = "big-" + UUID.randomUUID() + "@example.com";
        userService.register(email, "correct-horse", "Big Files");
        http = RestClient.builder().baseUrl("http://localhost:" + port)
                .defaultStatusHandler(HttpStatusCode::isError, (req, res) -> { })
                .build();
        @SuppressWarnings("unchecked")
        Map<String, Object> login = http.post().uri("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("email", email, "password", "correct-horse"))
                .retrieve().body(Map.class);
        token = (String) login.get("token");
    }

    /**
     * The mobile client's http package writes a part's filename as raw UTF-8 in its
     * Content-Disposition header; the container must not read it as ISO-8859-1.
     */
    @Test
    void aRawUtf8FilenameSurvivesTheRealMultipartParser() throws Exception {
        String boundary = "dart-http-boundary-abc";
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(("--" + boundary + "\r\n"
                + "content-type: application/json; charset=utf-8\r\n"
                + "content-disposition: form-data; name=\"request\"\r\n\r\n"
                + "{\"to\":[\"cy@acme.com\"],\"body\":\"\"}\r\n"
                + "--" + boundary + "\r\n"
                + "content-type: application/pdf\r\n"
                + "content-disposition: form-data; name=\"attachments\"; filename=\"menü.pdf\"\r\n\r\n")
                .getBytes(StandardCharsets.UTF_8));
        body.write(new byte[]{37, 80, 68, 70});
        body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));

        ResponseEntity<String> response = http.post().uri("/api/v1/conversations")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.parseMediaType("multipart/form-data; boundary=" + boundary))
                .body(body.toByteArray())
                .retrieve().toEntity(String.class);

        assertThat(response.getStatusCode().value()).isEqualTo(201);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<OutgoingAttachment>> files = ArgumentCaptor.forClass(List.class);
        verify(replyService).sendNewEmail(any(), eq(""), files.capture(), eq(List.of("cy@acme.com")),
                any(), anyString());
        assertThat(files.getValue()).singleElement().satisfies(f -> {
            assertThat(f.filename()).isEqualTo("menü.pdf");
            assertThat(f.contentType()).isEqualTo("application/pdf");
            assertThat(f.content()).containsExactly(37, 80, 68, 70);
        });
    }

    @Test
    void aFileOverTheLimitIsPayloadTooLargeAsJson() {

        MultiValueMap<String, Object> parts = new LinkedMultiValueMap<>();
        parts.add("request", part(Map.of("to", List.of("cy@acme.com"), "body", "big"),
                MediaType.APPLICATION_JSON));
        parts.add("attachments", part(new ByteArrayResource(new byte[2048]) {
            @Override
            public String getFilename() {
                return "big.bin";
            }
        }, MediaType.APPLICATION_OCTET_STREAM));
        @SuppressWarnings("rawtypes")
        ResponseEntity<Map> response = http.post().uri("/api/v1/conversations")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(parts)
                .retrieve().toEntity(Map.class);

        assertThat(response.getStatusCode().value()).isEqualTo(413);
        assertThat(response.getBody()).isNotNull();
        assertThat(((Map<?, ?>) response.getBody().get("error")).get("code")).isEqualTo("payload_too_large");
        verifyNoInteractions(replyService);
    }

    private static HttpEntity<Object> part(Object body, MediaType type) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(type);
        return new HttpEntity<>(body, headers);
    }
}
