package com.emailmessenger.api;

import com.emailmessenger.auth.UserService;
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
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * docs/API.md §5.8.2 through a real servlet container: MockMvc skips
 * multipart parsing, so only this shows an oversized upload getting the
 * JSON 413 (which depends on lazy multipart resolution).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.servlet.multipart.max-file-size=1KB")
class ApiUploadLimitIntegrationTest {

    @Autowired TestRestTemplate rest;
    @Autowired UserService userService;
    @Autowired ObjectMapper objectMapper;

    @Test
    void anOversizedFileIsAttachmentsTooLargeInTheJsonEnvelope() throws Exception {
        String email = "limit-" + System.nanoTime() + "@example.com";
        userService.register(email, "correct-horse", "Ada");
        ResponseEntity<String> login = rest.postForEntity("/api/v1/auth/login",
                new ApiDtos.LoginRequest(email, "correct-horse", null), String.class);
        String token = objectMapper.readTree(login.getBody()).get("token").asText();

        HttpHeaders jsonPart = new HttpHeaders();
        jsonPart.setContentType(MediaType.APPLICATION_JSON);
        HttpHeaders filePart = new HttpHeaders();
        filePart.setContentType(MediaType.APPLICATION_OCTET_STREAM);
        filePart.setContentDispositionFormData("attachments", "big.bin");
        MultiValueMap<String, Object> parts = new LinkedMultiValueMap<>();
        parts.add("request", new HttpEntity<>(Map.of("to", java.util.List.of("bob@acme.com"), "body", "hi"),
                jsonPart));
        parts.add("attachments", new HttpEntity<>(new ByteArrayResource(new byte[4096]), filePart));
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);

        ResponseEntity<String> response = rest.postForEntity("/api/v1/conversations",
                new HttpEntity<>(parts, headers), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
        assertThat(objectMapper.readTree(response.getBody()).at("/error/code").asText())
                .isEqualTo("attachments_too_large");
    }
}
