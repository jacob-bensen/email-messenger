package com.emailmessenger.auth;

import com.emailmessenger.billing.BillingException;
import com.emailmessenger.billing.StripeSubscriptionGateway;
import com.emailmessenger.domain.User;
import com.emailmessenger.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Not transactional: deletion commits its own transaction, as in production.
 * Two users with a row in every table that can hold one; one is deleted.
 */
@SpringBootTest
@AutoConfigureMockMvc
class AccountDataIntegrationTest {

    private static final String EMAIL = "leaving@example.com";
    private static final String STAYING = "staying@example.com";

    /** Tables without a user's rows of their own. */
    private static final List<String> NOT_PERSONAL = List.of("flyway_schema_history", "push_server_keys");

    @Autowired MockMvc mockMvc;
    @Autowired UserService userService;
    @Autowired UserRepository users;
    @Autowired AccountDeletionService deletions;
    @Autowired JdbcClient jdbc;
    @Autowired ObjectMapper json;
    @MockitoBean StripeSubscriptionGateway stripe;

    private Map<String, Long> before;

    @BeforeEach
    void setUp() {
        before = counts();
        fill(userService.register(STAYING, "password1", "Staying"), "stay");
        fill(userService.register(EMAIL, "password1", "Leaving"), "leave");
    }

    @AfterEach
    void cleanUp() {
        for (String email : List.of(EMAIL, STAYING)) {
            users.findByEmail(email).ifPresent(user -> deletions.delete(user, "password1"));
        }
    }

    @Test
    void everyTableOfTheDatabaseIsCovered() {
        assertThat(counts()).allSatisfy((table, rows) ->
                assertThat(rows).as("add a row for %s to fill(), and to AccountDeletionService", table)
                        .isGreaterThanOrEqualTo(before.get(table) + 2));
    }

    @Test
    void deletingRemovesEveryRowOfThatUserAndNoOther() {
        User leaving = users.findByEmail(EMAIL).orElseThrow();
        assertThat(deletions.delete(leaving, "password1")).isEqualTo(AccountDeletionService.Outcome.OK);

        assertThat(users.findByEmail(EMAIL)).isEmpty();
        verify(stripe).cancelNow("sub_leave");
        Map<String, Long> left = counts();
        users.findByEmail(STAYING).ifPresent(user -> deletions.delete(user, "password1"));
        Map<String, Long> none = counts();
        assertThat(none).isEqualTo(before);
        assertThat(left).allSatisfy((table, rows) -> assertThat(rows).as(table).isGreaterThan(before.get(table)));
    }

    @Test
    @WithMockUser(username = EMAIL)
    void aWrongPasswordDeletesNothing() throws Exception {
        mockMvc.perform(post("/account/delete").with(csrf()).param("confirmation", "nope"))
                .andExpect(redirectedUrl("/account/privacy#delete"));
        assertThat(users.findByEmail(EMAIL)).isPresent();
        verify(stripe, never()).cancelNow("sub_leave");
    }

    @Test
    @WithMockUser(username = EMAIL)
    void nothingIsDeletedWhileTheSubscriptionMayStillBeCharged() throws Exception {
        doThrow(new BillingException("down")).when(stripe).cancelNow("sub_leave");
        mockMvc.perform(post("/account/delete").with(csrf()).param("confirmation", "password1"))
                .andExpect(redirectedUrl("/account/privacy#delete"));
        assertThat(users.findByEmail(EMAIL)).isPresent();
        org.mockito.Mockito.reset(stripe);
    }

    @Test
    @WithMockUser(username = EMAIL)
    void deletingSignsOutAndTheOldSessionCannotGoOn() throws Exception {
        mockMvc.perform(post("/account/delete").with(csrf()).param("confirmation", "password1"))
                .andExpect(redirectedUrl("/login?account-deleted"));
        mockMvc.perform(get("/login?account-deleted")).andExpect(content().string(containsString("are deleted")));
        mockMvc.perform(get("/chats")).andExpect(redirectedUrl("/login"));
    }

    @Test
    @WithMockUser(username = EMAIL)
    void aGoogleOnlyAccountIsConfirmedByItsAddress() throws Exception {
        User user = users.findByEmail(EMAIL).orElseThrow();
        user.setPasswordSet(false);
        users.save(user);
        mockMvc.perform(get("/account/privacy")).andExpect(content().string(containsString("Type " + EMAIL)));
        assertThat(deletions.delete(user, "password1")).isEqualTo(AccountDeletionService.Outcome.NOT_CONFIRMED);
        assertThat(deletions.delete(user, " Leaving@example.com ")).isEqualTo(AccountDeletionService.Outcome.OK);
    }

    @Test
    @WithMockUser(username = EMAIL)
    void theExportHoldsTheUsersOwnDataAndNoSecrets() throws Exception {
        byte[] zip = mockMvc.perform(get("/account/export"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/zip"))
                .andExpect(header().string("Content-Disposition", containsString("attachment; filename=\"conexusmail-")))
                .andReturn().getResponse().getContentAsByteArray();
        Map<String, byte[]> files = unzip(zip);

        assertThat(files.keySet()).startsWith("README.txt", "account.json", "contacts.json", "messages.json").hasSize(5);
        JsonNode account = json.readTree(files.get("account.json"));
        assertThat(account.get("email").asText()).isEqualTo(EMAIL);
        assertThat(account.get("mailboxes").get(0).get("address").asText()).isEqualTo("leave@mail.example");
        assertThat(account.get("createdAt").asText()).endsWith("Z");
        assertThat(json.readTree(files.get("contacts.json"))).hasSize(1);

        JsonNode messages = json.readTree(files.get("messages.json"));
        assertThat(messages).hasSize(2);
        JsonNode message = messages.get(0);
        assertThat(message.get("text").asText()).isEqualTo("Text for leave");
        assertThat(message.get("from").asText()).isEqualTo("ada@leave.example");
        assertThat(message.get("sentAt").asText()).isEqualTo("2026-01-02T09:00:00Z");
        assertThat(message.get("recipients").get(0).get("type").asText()).isEqualTo("TO");
        String path = message.get("files").get(0).get("file").asText();
        assertThat(path).startsWith("attachments/").endsWith("-.._leave.txt");
        assertThat(files.get(path)).isEqualTo("file".getBytes(StandardCharsets.UTF_8));

        files.values().forEach(bytes -> assertThat(new String(bytes, StandardCharsets.UTF_8))
                .doesNotContain("stay", "SECRET", "$2a$"));
    }

    private static Map<String, byte[]> unzip(byte[] bytes) throws Exception {
        Map<String, byte[]> files = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                files.put(entry.getName(), zip.readAllBytes());
            }
        }
        return files;
    }

    private Map<String, Long> counts() {
        Map<String, Long> counts = new LinkedHashMap<>();
        jdbc.sql("SELECT table_name FROM information_schema.tables WHERE table_schema = 'PUBLIC' ORDER BY 1")
                .query(String.class).list().stream()
                .filter(table -> !NOT_PERSONAL.contains(table.toLowerCase()))
                .forEach(table -> counts.put(table.toLowerCase(),
                        jdbc.sql("SELECT COUNT(*) FROM \"" + table + "\"").query(Long.class).single()));
        return counts;
    }

    /** One row at least in every table; {@code tag} tells the two users' rows apart. */
    private void fill(User user, String tag) {
        long id = user.getId();
        String email = user.getEmail();
        insert("mail_accounts", "user_id, host, port, ssl, username, password_ciphertext, created_at, updated_at",
                id, "imap.example", 993, true, tag + "@mail.example", "SECRET");
        long contact = insert("participants", "owner_id, email, display_name, created_at",
                id, "ada@" + tag + ".example", "Ada");
        long thread = insert("email_threads", "owner_id, subject, root_message_id, conversation_key, created_at, updated_at",
                id, "Subject", "<" + tag + "@x>", "key-" + tag);
        long message = message(thread, contact, tag, 1);
        message(thread, contact, tag, 2);
        jdbc.sql("UPDATE messages SET resent_message_id = (SELECT MAX(id) FROM messages) WHERE id = ?").param(message).update();
        insert("message_recipients", "message_id, participant_id, recipient_type", message, contact, "TO");
        long file = insert("attachments", "message_id, filename, content_stored, created_at", message, "../" + tag + ".txt", true);
        jdbc.sql("INSERT INTO attachment_contents (attachment_id, content) VALUES (?, ?)")
                .params(file, "file".getBytes(StandardCharsets.UTF_8)).update();
        jdbc.sql("INSERT INTO signature_snapshots (message_id, owner_id, sender_email, sent_at, has_card) VALUES (?, ?, 'a', CURRENT_TIMESTAMP, FALSE)")
                .params(message, id).update();
        insert("saved_searches", "owner_id, name, created_at, updated_at", id, "Search");
        insert("digest_email_preferences", "user_id, opt_out_token, created_at, updated_at", id, "SECRET-" + tag);
        long team = insert("teams", "owner_user_id, name, created_at", id, "Team");
        insert("team_members", "team_id, user_id, role, joined_at", team, id, "OWNER");
        insert("team_invites", "team_id, invited_by_user_id, invitee_email, token_hash, expires_at, created_at", team, id,
                "x@example.com", "SECRET-" + tag, java.sql.Timestamp.valueOf("2030-01-01 00:00:00"));
        long subscription = insert("subscriptions",
                "user_id, plan, status, stripe_customer_id, stripe_subscription_id, created_at, updated_at",
                id, "PRO", "active", "cus_" + tag, "sub_" + tag);
        insert("plan_change_events", "subscription_id, user_id, from_plan, to_plan, occurred_at", subscription, id, "FREE", "PRO");
        insert("password_reset_tokens", "user_id, token_hash, expires_at, created_at", id, "SECRET-" + tag,
                java.sql.Timestamp.valueOf("2030-01-01 00:00:00"));
        insert("email_verifications", "user_id, token_hash, expires_at, created_at", id, "SECRET-" + tag,
                java.sql.Timestamp.valueOf("2030-01-01 00:00:00"));
        insert("auth_events", "user_id, email, event_type, created_at", id, email, "LOGIN_SUCCESS");
        insert("api_tokens", "user_id, token_hash, created_at, expires_at", id, "SECRET-" + tag);
        insert("api_send_requests", "user_id, idempotency_key, fingerprint, status, created_at", id, "k-" + tag, "f", "PENDING");
        insert("push_subscriptions", "user_id, endpoint, p256dh, auth, created_at", id, "https://" + tag, "SECRET", "SECRET");
        jdbc.sql("INSERT INTO persistent_logins (username, series, token, last_used) VALUES (?, ?, 't', CURRENT_TIMESTAMP)")
                .params(email, "s-" + tag).update();
    }

    private long message(long thread, long sender, String tag, int n) {
        return insert("messages", "thread_id, sender_id, subject, body_plain, message_id_header, sent_at, outbound, created_at",
                thread, sender, "Subject", "Text for " + tag, "<" + tag + n + "@x>",
                java.sql.Timestamp.valueOf("2026-01-02 09:00:00"), false);
    }

    /** Columns beyond the given values (all of them dates) get the current time. */
    private long insert(String table, String columns, Object... values) {
        int count = columns.split(",").length;
        String marks = "?, ".repeat(values.length) + "CURRENT_TIMESTAMP, ".repeat(count - values.length);
        jdbc.sql("INSERT INTO " + table + " (" + columns + ") VALUES (" + marks.substring(0, marks.length() - 2) + ")")
                .params(List.of(values)).update();
        return jdbc.sql("SELECT MAX(id) FROM " + table).query(Long.class).single();
    }
}
