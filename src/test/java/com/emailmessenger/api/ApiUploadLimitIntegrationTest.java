package com.emailmessenger.api;

import com.emailmessenger.auth.UserService;
import com.emailmessenger.service.ReplyService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * docs/API.md §5.8.2 size limits, through a real servlet container: the multipart body is parsed
 * (and rejected) by Tomcat before any API handler runs, which MockMvc does not reproduce.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.servlet.multipart.max-file-size=1KB",
        "spring.servlet.multipart.max-request-size=4KB"})
class ApiUploadLimitIntegrationTest {

    @Autowired TestRestTemplate http;
    @Autowired ObjectMapper objectMapper;
    @Autowired UserService userService;
    @MockitoBean ReplyService replyService;

    @Test
    void anOversizedFileIsPayloadTooLargeInTheJsonEnvelope() throws Exception {
        String token = signIn();

        ResponseEntity<String> response = post(token, new byte[2048]);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
        assertThat(response.getHeaders().getContentType().isCompatibleWith(MediaType.APPLICATION_JSON)).isTrue();
        JsonNode error = objectMapper.readTree(response.getBody()).get("error");
        assertThat(error.get("code").asText()).isEqualTo("payload_too_large");
        assertThat(error.get("message").asText()).contains("10 MB");
        verifyNoInteractions(replyService);
    }

    @Test
    void aFileWithinTheLimitReachesTheApi() throws Exception {
        String token = signIn();

        ResponseEntity<String> response = post(token, new byte[100]);

        // Parsed and handled: the made-up conversation key is the API's own 404, not a 413.
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(objectMapper.readTree(response.getBody()).at("/error/code").asText()).isEqualTo("not_found");
    }

    private ResponseEntity<String> post(String token, byte[] fileBytes) throws Exception {
        HttpHeaders requestHeaders = new HttpHeaders();
        requestHeaders.setContentType(MediaType.APPLICATION_JSON);
        HttpHeaders fileHeaders = new HttpHeaders();
        fileHeaders.setContentType(MediaType.APPLICATION_OCTET_STREAM);
        MultiValueMap<String, Object> parts = new LinkedMultiValueMap<>();
        parts.add("request", new HttpEntity<>(objectMapper.writeValueAsString(Map.of("body", "hi")),
                requestHeaders));
        parts.add("attachments", new HttpEntity<>(new ByteArrayResource(fileBytes) {
            @Override
            public String getFilename() {
                return "big.bin";
            }
        }, fileHeaders));
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        headers.setBearerAuth(token);
        headers.setAccept(java.util.List.of(MediaType.APPLICATION_JSON));
        return http.postForEntity("/api/v1/conversations/0123456789abcdef0123456789abcdef/messages",
                new HttpEntity<>(parts, headers), String.class);
    }

    private String signIn() throws Exception {
        String email = "upload-" + UUID.randomUUID() + "@example.com";
        userService.register(email, "correct-horse", "Uploader");
        ResponseEntity<String> login = http.postForEntity("/api/v1/auth/login",
                new ApiDtos.LoginRequest(email, "correct-horse", null), String.class);
        assertThat(login.getStatusCode()).isEqualTo(HttpStatus.OK);
        return objectMapper.readTree(login.getBody()).get("token").asText();
    }
}
