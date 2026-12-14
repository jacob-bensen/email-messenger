package com.emailmessenger.api;

import com.emailmessenger.auth.UserService;
import com.emailmessenger.billing.StripeCheckoutGateway;
import com.emailmessenger.billing.StripePortalGateway;
import com.emailmessenger.repository.PasswordResetTokenRepository;
import com.emailmessenger.service.ReplyService;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ApiForgotPasswordIntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired UserService userService;
    @Autowired PasswordResetTokenRepository tokens;

    @MockitoBean JavaMailSender mailSender;
    @MockitoBean StripeCheckoutGateway stripeCheckout;
    @MockitoBean StripePortalGateway stripePortal;
    @MockitoBean ReplyService replyService;

    @BeforeEach
    void stubMimeFactory() {
        when(mailSender.createMimeMessage()).thenReturn(new MimeMessage((Session) null));
    }

    private org.springframework.test.web.servlet.ResultActions forgot(String body) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/password/forgot")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    @Test
    void knownEmailGetsALinkWithoutATokenOrSession() throws Exception {
        userService.register("ada@example.com", "correct-horse", "Ada");

        forgot("{\"email\":\" ADA@example.com \"}")
                .andExpect(status().isAccepted())
                .andExpect(header().doesNotExist("Set-Cookie"))
                .andExpect(content().string(""));

        verify(mailSender).send(any(MimeMessage.class));
        assertThat(tokens.count()).isOne();
    }

    @Test
    void unknownEmailGetsTheSameAnswerAndNoMail() throws Exception {
        forgot("{\"email\":\"ghost@example.com\"}")
                .andExpect(status().isAccepted())
                .andExpect(content().string(""));

        verify(mailSender, never()).send(any(MimeMessage.class));
    }

    @Test
    void blankEmailIsAValidationError() throws Exception {
        forgot("{\"email\":\"  \"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("validation_failed"));
    }
}
