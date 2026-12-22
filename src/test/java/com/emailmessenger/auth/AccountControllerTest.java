package com.emailmessenger.auth;

import com.emailmessenger.billing.BillingPeriod;
import com.emailmessenger.billing.StripeCheckoutGateway;
import com.emailmessenger.billing.StripePortalGateway;
import com.emailmessenger.domain.ApiToken;
import com.emailmessenger.domain.Plan;
import com.emailmessenger.domain.Subscription;
import com.emailmessenger.domain.User;
import com.emailmessenger.repository.ApiTokenRepository;
import com.emailmessenger.repository.SubscriptionRepository;
import com.emailmessenger.repository.UserRepository;
import com.emailmessenger.service.ReplyService;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AccountControllerTest {

    @Autowired MockMvc mockMvc;
    @Autowired UserService userService;
    @Autowired UserRepository users;
    @Autowired SubscriptionRepository subscriptions;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired ApiTokenRepository apiTokens;

    @MockitoBean JavaMailSender mailSender;
    @MockitoBean StripeCheckoutGateway stripeCheckout;
    @MockitoBean StripePortalGateway stripePortal;
    @MockitoBean ReplyService replyService;

    @BeforeEach
    void stubMimeFactory() {
        when(mailSender.createMimeMessage())
                .thenReturn(new MimeMessage((Session) null));
    }

    @Test
    void accountPageRequiresAuthentication() throws Exception {
        mockMvc.perform(get("/account"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("http://localhost/login"));
    }

    @Test
    @WithMockUser(username = "ada@example.com")
    void accountPageRendersCurrentUserInfo() throws Exception {
        userService.register("ada@example.com", "password1", "Ada Lovelace");

        mockMvc.perform(get("/account"))
                .andExpect(status().isOk())
                .andExpect(view().name("account"))
                .andExpect(model().attribute("currentEmail", "ada@example.com"))
                .andExpect(model().attribute("displayName", "Ada Lovelace"))
                .andExpect(model().attribute("passwordSet", true))
                .andExpect(content().string(containsString("action=\"/account/password\"")))
                .andExpect(content().string(containsString("ada@example.com")));
    }

    @Test
    @WithMockUser(username = "gonly@example.com")
    void googleOnlyAccountSeesNoPasswordOrEmailForms() throws Exception {
        userService.register("gonly@example.com", "password1", "G Only");
        User user = users.findByEmail("gonly@example.com").orElseThrow();
        user.setGoogleSubject("sub-gonly");
        user.setPasswordSet(false);
        users.save(user);

        mockMvc.perform(get("/account"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("passwordSet", false))
                .andExpect(content().string(containsString("has no password to change")))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("action=\"/account/password\""))))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("action=\"/account/email\""))));
    }

    @Test
    @WithMockUser(username = "settings@example.com")
    void settingsSubsectionsRenderWithTheSecondaryNav() throws Exception {
        userService.register("settings@example.com", "password1", "Settings User");

        for (String path : new String[]{"/account/notifications", "/account/appearance", "/account/privacy"}) {
            mockMvc.perform(get(path))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("class=\"settings-nav\"")))
                    .andExpect(content().string(containsString("Coming soon")));
        }
    }

    @Test
    @WithMockUser(username = "appearance@example.com")
    void savingAppearanceWritesCookiesAndAppliesThemeAttributes() throws Exception {
        userService.register("appearance@example.com", "password1", null);

        var posted = mockMvc.perform(post("/account/appearance")
                        .with(SecurityMockMvcRequestPostProcessors.csrf())
                        .param("theme", "dark")
                        .param("accent", "blue"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/account/appearance"))
                .andReturn();
        assertThat(posted.getResponse().getCookie("theme").getValue()).isEqualTo("dark");
        assertThat(posted.getResponse().getCookie("accent").getValue()).isEqualTo("blue");

        String body = mockMvc.perform(get("/account/appearance")
                        .cookie(new jakarta.servlet.http.Cookie("theme", "dark"),
                                new jakarta.servlet.http.Cookie("accent", "blue")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(body).contains("data-theme=\"dark\"");
        assertThat(body).contains("data-accent=\"blue\"");
    }

    @Test
    @WithMockUser(username = "pwok@example.com")
    void changePasswordHappyPathFlashesOkAndRedirects() throws Exception {
        User user = userService.register("pwok@example.com", "password1", "PwOk");

        mockMvc.perform(post("/account/password")
                        .with(SecurityMockMvcRequestPostProcessors.csrf())
                        .param("currentPassword", "password1")
                        .param("newPassword", "brand-new-12"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/account"))
                .andExpect(flash().attribute("passwordOutcome", "OK"));

        User reloaded = users.findById(user.getId()).orElseThrow();
        assertThat(passwordEncoder.matches("brand-new-12", reloaded.getPasswordHash())).isTrue();
    }

    @Test
    @WithMockUser(username = "pwwrong@example.com")
    void changePasswordWithWrongCurrentFlashesError() throws Exception {
        User user = userService.register("pwwrong@example.com", "password1", null);

        mockMvc.perform(post("/account/password")
                        .with(SecurityMockMvcRequestPostProcessors.csrf())
                        .param("currentPassword", "nope")
                        .param("newPassword", "brand-new-12"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/account"))
                .andExpect(flash().attribute("passwordOutcome", "CURRENT_INCORRECT"));

        User reloaded = users.findById(user.getId()).orElseThrow();
        assertThat(passwordEncoder.matches("password1", reloaded.getPasswordHash())).isTrue();
    }

    @Test
    @WithMockUser(username = "pwlock@example.com")
    void fiveWrongCurrentPasswordsLockBothForms() throws Exception {
        userService.register("pwlock@example.com", "password1", null);
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/account/password")
                            .with(SecurityMockMvcRequestPostProcessors.csrf())
                            .param("currentPassword", "nope")
                            .param("newPassword", "brand-new-12"))
                    .andExpect(flash().attribute("passwordOutcome", "CURRENT_INCORRECT"));
        }

        mockMvc.perform(post("/account/password")
                        .with(SecurityMockMvcRequestPostProcessors.csrf())
                        .param("currentPassword", "password1")
                        .param("newPassword", "brand-new-12"))
                .andExpect(flash().attribute("passwordOutcome", "TOO_MANY_ATTEMPTS"));
        mockMvc.perform(post("/account/email")
                        .with(SecurityMockMvcRequestPostProcessors.csrf())
                        .param("currentPassword", "password1")
                        .param("newEmail", "pwlock2@example.com"))
                .andExpect(flash().attribute("emailOutcome", "TOO_MANY_ATTEMPTS"));

        String body = mockMvc.perform(get("/account").flashAttr("passwordOutcome", "TOO_MANY_ATTEMPTS"))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).contains("Too many wrong passwords.").contains("Wrong current password");
    }

    @Test
    @WithMockUser(username = "pwshort@example.com")
    void changePasswordWithShortNewFlashesError() throws Exception {
        userService.register("pwshort@example.com", "password1", null);

        mockMvc.perform(post("/account/password")
                        .with(SecurityMockMvcRequestPostProcessors.csrf())
                        .param("currentPassword", "password1")
                        .param("newPassword", "short"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("passwordOutcome", "NEW_TOO_SHORT"));
    }

    @Test
    @WithMockUser(username = "rename@example.com")
    void changeDisplayNameSavesAndFlashesOk() throws Exception {
        User user = userService.register("rename@example.com", "password1", "Old Name");

        mockMvc.perform(post("/account/display-name")
                        .with(SecurityMockMvcRequestPostProcessors.csrf())
                        .param("displayName", "  New Name "))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/account"))
                .andExpect(flash().attribute("displayNameOutcome", "OK"));

        assertThat(users.findById(user.getId()).orElseThrow().getDisplayName()).isEqualTo("New Name");
    }

    @Test
    @WithMockUser(username = "renamelong@example.com")
    void changeDisplayNameTooLongFlashesError() throws Exception {
        User user = userService.register("renamelong@example.com", "password1", "Kept");

        mockMvc.perform(post("/account/display-name")
                        .with(SecurityMockMvcRequestPostProcessors.csrf())
                        .param("displayName", "x".repeat(101)))
                .andExpect(flash().attribute("displayNameOutcome", "TOO_LONG"));

        assertThat(users.findById(user.getId()).orElseThrow().getDisplayName()).isEqualTo("Kept");
    }

    @Test
    @WithMockUser(username = "nameform@example.com")
    void accountPageShowsTheDisplayNameForm() throws Exception {
        userService.register("nameform@example.com", "password1", "Ada Form");

        String body = mockMvc.perform(get("/account"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(body).contains("action=\"/account/display-name\"");
        assertThat(body).contains("value=\"Ada Form\"");
    }

    @Test
    void changePasswordRequiresCsrf() throws Exception {
        mockMvc.perform(post("/account/password")
                        .with(SecurityMockMvcRequestPostProcessors.user("noone@example.com"))
                        .param("currentPassword", "password1")
                        .param("newPassword", "brand-new-12"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "emok@example.com")
    void changeEmailHappyPathLogsOutAndRedirectsToLogin() throws Exception {
        User user = userService.register("emok@example.com", "password1", null);

        mockMvc.perform(post("/account/email")
                        .with(SecurityMockMvcRequestPostProcessors.csrf())
                        .param("currentPassword", "password1")
                        .param("newEmail", "fresh@example.com"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login?email-changed"));

        User reloaded = users.findById(user.getId()).orElseThrow();
        assertThat(reloaded.getEmail()).isEqualTo("fresh@example.com");
        assertThat(reloaded.getEmailVerifiedAt()).isNull();
        verify(mailSender).send(any(MimeMessage.class));
    }

    @Test
    @WithMockUser(username = "emwrong@example.com")
    void changeEmailWithWrongPasswordFlashesError() throws Exception {
        User user = userService.register("emwrong@example.com", "password1", null);

        mockMvc.perform(post("/account/email")
                        .with(SecurityMockMvcRequestPostProcessors.csrf())
                        .param("currentPassword", "nope")
                        .param("newEmail", "fresh@example.com"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/account"))
                .andExpect(flash().attribute("emailOutcome", "CURRENT_INCORRECT"));

        User reloaded = users.findById(user.getId()).orElseThrow();
        assertThat(reloaded.getEmail()).isEqualTo("emwrong@example.com");
    }

    @Test
    @WithMockUser(username = "emtaken@example.com")
    void changeEmailToTakenAddressFlashesError() throws Exception {
        userService.register("incumbent@example.com", "password1", null);
        User user = userService.register("emtaken@example.com", "password1", null);

        mockMvc.perform(post("/account/email")
                        .with(SecurityMockMvcRequestPostProcessors.csrf())
                        .param("currentPassword", "password1")
                        .param("newEmail", "incumbent@example.com"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/account"))
                .andExpect(flash().attribute("emailOutcome", "EMAIL_TAKEN"));

        User reloaded = users.findById(user.getId()).orElseThrow();
        assertThat(reloaded.getEmail()).isEqualTo("emtaken@example.com");
    }

    @Test
    @WithMockUser(username = "billed@example.com")
    void accountPageShowsActiveAnnualCadenceAndRenewalDate() throws Exception {
        User user = userService.register("billed@example.com", "password1", null);
        Subscription sub = new Subscription(user, "cus_billed", "active");
        sub.setPlan(Plan.PRO);
        sub.setBillingPeriod(BillingPeriod.ANNUAL);
        sub.setCurrentPeriodEnd(java.time.LocalDateTime.of(2027, 6, 7, 12, 0));
        subscriptions.save(sub);

        mockMvc.perform(get("/account"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Pro · Annual")))
                .andExpect(content().string(containsString("2027-06-07")));
    }

    @Test
    @WithMockUser(username = "trialing@example.com")
    void accountPageShowsTrialCadenceWithTrialEnd() throws Exception {
        User user = userService.register("trialing@example.com", "password1", null);
        Subscription sub = new Subscription(user, "cus_trial", "trialing");
        sub.setPlan(Plan.PRO);
        sub.setBillingPeriod(BillingPeriod.MONTHLY);
        sub.setTrialEndsAt(java.time.LocalDateTime.of(2026, 6, 22, 12, 0));
        subscriptions.save(sub);

        mockMvc.perform(get("/account"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Pro · Monthly trial")))
                .andExpect(content().string(containsString("2026-06-22")));
    }

    @Test
    @WithMockUser(username = "nosub@example.com")
    void accountPageOmitsSubscriptionCardForFreeUser() throws Exception {
        userService.register("nosub@example.com", "password1", null);

        mockMvc.perform(get("/account"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("billing", (Object) null));
    }

    @Test
    @WithMockUser(username = "eminvalid@example.com")
    void changeEmailWithInvalidFormatFlashesError() throws Exception {
        userService.register("eminvalid@example.com", "password1", null);

        mockMvc.perform(post("/account/email")
                        .with(SecurityMockMvcRequestPostProcessors.csrf())
                        .param("currentPassword", "password1")
                        .param("newEmail", "not-an-email"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("emailOutcome", "EMAIL_INVALID"));
    }

    @Test
    @WithMockUser(username = "devices@example.com")
    void accountPageListsSignedInAppsAndSignsOneOut() throws Exception {
        User user = userService.register("devices@example.com", "password1", null);
        ApiToken phone = apiTokens.save(new ApiToken(user, "a".repeat(64), "Pixel 9",
                LocalDateTime.now(), LocalDateTime.now().plusDays(30)));
        apiTokens.save(new ApiToken(user, "b".repeat(64), "iPad",
                LocalDateTime.now(), LocalDateTime.now().plusDays(30)));

        mockMvc.perform(get("/account"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Pixel 9")))
                .andExpect(content().string(containsString("Sign out of all apps")));

        mockMvc.perform(post("/account/devices/" + phone.getId() + "/revoke")
                        .with(SecurityMockMvcRequestPostProcessors.csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/account#devices"))
                .andExpect(flash().attribute("devicesOutcome", "REVOKED"));
        assertThat(apiTokens.findById(phone.getId())).isEmpty();

        mockMvc.perform(post("/account/devices/" + phone.getId() + "/revoke")
                        .with(SecurityMockMvcRequestPostProcessors.csrf()))
                .andExpect(flash().attribute("devicesOutcome", "NOT_FOUND"));
    }

    @Test
    @WithMockUser(username = "devices@example.com")
    void cannotSignOutAnotherUsersApp() throws Exception {
        userService.register("devices@example.com", "password1", null);
        User bob = userService.register("bob@example.com", "password1", null);
        ApiToken bobs = apiTokens.save(new ApiToken(bob, "c".repeat(64), "Bob's phone",
                LocalDateTime.now(), LocalDateTime.now().plusDays(30)));

        mockMvc.perform(post("/account/devices/" + bobs.getId() + "/revoke")
                        .with(SecurityMockMvcRequestPostProcessors.csrf()))
                .andExpect(flash().attribute("devicesOutcome", "NOT_FOUND"));
        assertThat(apiTokens.findById(bobs.getId())).isPresent();
    }

    @Test
    @WithMockUser(username = "devices@example.com")
    void signOutOfAllAppsRevokesOnlyOwnTokens() throws Exception {
        User user = userService.register("devices@example.com", "password1", null);
        User bob = userService.register("bob@example.com", "password1", null);
        apiTokens.save(new ApiToken(user, "d".repeat(64), "Pixel 9",
                LocalDateTime.now(), LocalDateTime.now().plusDays(30)));
        apiTokens.save(new ApiToken(user, "e".repeat(64), null,
                LocalDateTime.now(), LocalDateTime.now().plusDays(30)));
        apiTokens.save(new ApiToken(bob, "f".repeat(64), "Bob's phone",
                LocalDateTime.now(), LocalDateTime.now().plusDays(30)));

        mockMvc.perform(post("/account/devices/revoke-all")
                        .with(SecurityMockMvcRequestPostProcessors.csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("devicesOutcome", "REVOKED_ALL"));

        assertThat(apiTokens.findAll()).extracting(ApiToken::getDeviceName).containsExactly("Bob's phone");
    }
}
