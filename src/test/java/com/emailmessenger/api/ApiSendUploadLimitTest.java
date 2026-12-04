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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * docs/API.md §5.8.2 size caps. Needs a real server: MockMvc skips multipart parsing, which is
 * where {@code spring.servlet.multipart.max-file-size} is enforced.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ApiSendUploadLimitTest {

    @Autowired TestRestTemplate rest;
    @Autowired UserService userService;
    @Autowired ObjectMapper objectMapper;

    @Test
    void aFileOverTenMegabytesIsAJson413() throws Exception {
        String email = "limit-" + UUID.randomUUID() + "@example.com";
        userService.register(email, "correct-horse", "Limit Tester");
        HttpHeaders json = new HttpHeaders();
        json.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<String> login = rest.postForEntity("/api/v1/auth/login", new HttpEntity<>(
                objectMapper.writeValueAsString(Map.of("email", email, "password", "correct-horse")), json),
                String.class);
        assertThat(login.getStatusCode()).isEqualTo(HttpStatus.OK);
        String token = objectMapper.readTree(login.getBody()).get("token").asText();

        HttpHeaders messageHeaders = new HttpHeaders();
        messageHeaders.setContentType(MediaType.APPLICATION_JSON);
        MultiValueMap<String, Object> parts = new LinkedMultiValueMap<>();
        parts.add("message", new HttpEntity<>("{\"to\":[\"cy@acme.com\"],\"body\":\"big\"}", messageHeaders));
        parts.add("attachments", new ByteArrayResource(new byte[10 * 1024 * 1024 + 1]) {
            @Override
            public String getFilename() {
                return "big.bin";
            }
        });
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
