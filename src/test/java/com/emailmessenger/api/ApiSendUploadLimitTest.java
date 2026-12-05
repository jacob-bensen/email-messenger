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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * docs/API.md §5.8.2 size limits, through a real servlet container (MockMvc does not enforce
 * multipart limits). Limits are shrunk so the test stays small.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.servlet.multipart.max-file-size=1KB",
        "spring.servlet.multipart.max-request-size=4KB"})
class ApiSendUploadLimitTest {

    @Autowired TestRestTemplate rest;
    @Autowired ObjectMapper objectMapper;
    @Autowired UserService userService;
    @MockitoBean ReplyService replyService;

    @Test
    void anOversizedFileIsA413JsonEnvelopeAndNothingIsSent() throws Exception {
        userService.register("limit@example.com", "correct-horse", "Lim It");
        ResponseEntity<String> login = rest.postForEntity("/api/v1/auth/login",
                new ApiDtos.LoginRequest("limit@example.com", "correct-horse", null), String.class);
        String token = objectMapper.readTree(login.getBody()).get("token").asText();

        HttpHeaders jsonPart = new HttpHeaders();
        jsonPart.setContentType(MediaType.APPLICATION_JSON);
        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("message", new HttpEntity<>(
                objectMapper.writeValueAsString(Map.of("to", java.util.List.of("bob@acme.com"), "body", "big")),
                jsonPart));
        body.add("files", new ByteArrayResource(new byte[2048]) {
            @Override
            public String getFilename() {
                return "big.bin";
            }
        });
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);

        ResponseEntity<String> response = rest.postForEntity("/api/v1/conversations",
                new HttpEntity<>(body, headers), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
        JsonNode error = objectMapper.readTree(response.getBody()).get("error");
        assertThat(error.get("code").asText()).isEqualTo("payload_too_large");
        verifyNoInteractions(replyService);
    }
}
