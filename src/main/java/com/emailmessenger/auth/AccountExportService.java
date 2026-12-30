package com.emailmessenger.auth;

import com.emailmessenger.domain.User;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Everything kept for an account as one ZIP: account.json, contacts.json,
 * messages.json and the files. No passwords, tokens or keys. Read page by page
 * and written as it goes, so a large mailbox is never held in memory.
 */
@Service
class AccountExportService {

    private static final int PAGE = 200;
    private static final int MAX_FILENAME = 120;

    private static final String README = """
            Your ConexusMail data

            account.json   your account, mailboxes, plan, teams and recent account activity
            contacts.json  the people in your mail
            messages.json  every message; "chat" groups them as on the website, "files" names
                           the attachments in the attachments folder. Times are in UTC.
            attachments/   the files themselves. Files over 10 MB, and files of messages
                           imported before December 2026, were never stored.
            """;

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    AccountExportService(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    void write(User user, OutputStream out) throws IOException {
        long id = user.getId();
        ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8);
        zip.putNextEntry(new ZipEntry("README.txt"));
        zip.write(README.getBytes(StandardCharsets.UTF_8));
        entry(zip, "account.json", g -> g.writePOJO(account(user)));
        entry(zip, "contacts.json", g -> g.writePOJO(rows("""
                SELECT email, display_name AS "nameInMail", given_name AS "nameYouGave",
                       pictures_allowed AS "picturesAlwaysLoad"
                  FROM participants WHERE owner_id = :id ORDER BY email""", id)));
        entry(zip, "messages.json", g -> writeMessages(g, id));
        writeFiles(zip, id);
        // Not in a finally: a ZIP that broke off must not look complete.
        zip.finish();
    }

    private Map<String, Object> account(User user) {
        long id = user.getId();
        Map<String, Object> account = new LinkedHashMap<>(rows("""
                SELECT email, display_name AS "displayName", created_at AS "createdAt",
                       load_pictures AS "loadPictures"
                  FROM users WHERE id = :id""", id).get(0));
        account.put("mailboxes", rows("""
                SELECT username AS "address", host, port, signature, created_at AS "connectedAt",
                       last_synced_at AS "lastSyncedAt"
                  FROM mail_accounts WHERE user_id = :id ORDER BY id""", id));
        account.put("subscription", rows("""
                SELECT plan, status, billing_period AS "billingPeriod", trial_ends_at AS "trialEndsAt",
                       current_period_end AS "currentPeriodEnd", created_at AS "createdAt"
                  FROM subscriptions WHERE user_id = :id""", id));
        account.put("teams", rows("""
                SELECT t.name, tm.role, tm.joined_at AS "joinedAt"
                  FROM team_members tm JOIN teams t ON t.id = tm.team_id
                 WHERE tm.user_id = :id ORDER BY tm.id""", id));
        account.put("savedSearches", rows("""
                SELECT name, query_text AS "text", sender_email AS "sender", created_at AS "createdAt"
                  FROM saved_searches WHERE owner_id = :id ORDER BY id""", id));
        account.put("signedInApps", rows("""
                SELECT device_name AS "device", created_at AS "signedInAt", last_used_at AS "lastUsedAt"
                  FROM api_tokens WHERE user_id = :id ORDER BY id""", id));
        account.put("activity", rows("""
                SELECT event_type AS "event", ip_address AS "ipAddress", created_at AS "at"
                  FROM auth_events WHERE user_id = :id ORDER BY id""", id));
        return account;
    }

    private void writeMessages(JsonGenerator g, long ownerId) throws IOException {
        g.writeStartArray();
        paged("""
                SELECT m.id, t.conversation_key AS "chat", m.thread_id AS "thread", m.subject,
                       m.sent_at AS "sentAt", m.outbound AS "sentByYou", p.email AS "from",
                       m.delivery_error AS "deliveryError", m.body_plain AS "text", m.body_html AS "html"
                  FROM messages m JOIN email_threads t ON t.id = m.thread_id
                  JOIN participants p ON p.id = m.sender_id
                 WHERE t.owner_id = :owner AND m.id > :after ORDER BY m.id LIMIT :page""", ownerId, page -> {
            List<Object> ids = page.stream().map(m -> m.get("id")).toList();
            Map<Object, List<Map<String, Object>>> recipients = byMessage("""
                    SELECT r.message_id AS "message", r.recipient_type AS "type", p.email
                      FROM message_recipients r JOIN participants p ON p.id = r.participant_id
                     WHERE r.message_id IN (:ids) ORDER BY r.id""", ids);
            Map<Object, List<Map<String, Object>>> files = byMessage("""
                    SELECT a.message_id AS "message", a.id, a.filename AS "name", a.mime_type AS "type",
                           a.size_bytes AS "size", a.content_stored AS "stored"
                      FROM attachments a WHERE a.message_id IN (:ids) ORDER BY a.id""", ids);
            for (Map<String, Object> message : page) {
                Object id = message.get("id");
                message.put("recipients", without("message", recipients.getOrDefault(id, List.of())));
                List<Map<String, Object>> attached = files.getOrDefault(id, List.of());
                for (Map<String, Object> file : attached) {
                    if (Boolean.TRUE.equals(file.remove("stored"))) {
                        file.put("file", path(file));
                    }
                    file.remove("id");
                }
                message.put("files", without("message", attached));
                g.writePOJO(message);
            }
        });
        g.writeEndArray();
    }

    private void writeFiles(ZipOutputStream zip, long ownerId) throws IOException {
        paged("""
                SELECT a.id, a.filename AS "name"
                  FROM attachments a JOIN messages m ON m.id = a.message_id
                  JOIN email_threads t ON t.id = m.thread_id
                 WHERE t.owner_id = :owner AND a.content_stored = TRUE AND a.id > :after
                 ORDER BY a.id LIMIT :page""", ownerId, page -> {
            for (Map<String, Object> file : page) {
                byte[] content = jdbc.sql("SELECT content FROM attachment_contents WHERE attachment_id = :id")
                        .param("id", file.get("id")).query((row, n) -> row.getBytes(1)).optional().orElse(null);
                if (content != null) {
                    zip.putNextEntry(new ZipEntry(path(file)));
                    zip.write(content);
                    zip.closeEntry();
                }
            }
        });
    }

    /** Numbered, so names never clash; and no name leads out of the folder when unpacked. */
    private static String path(Map<String, Object> file) {
        String name = String.valueOf(file.get("name")).replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]+", "_");
        return "attachments/" + file.get("id") + "-"
                + (name.length() <= MAX_FILENAME ? name : name.substring(name.length() - MAX_FILENAME));
    }

    private void entry(ZipOutputStream zip, String name, Writer<JsonGenerator> body) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        JsonGenerator g = json.createGenerator(zip).disable(JsonGenerator.Feature.AUTO_CLOSE_TARGET)
                .useDefaultPrettyPrinter();
        body.write(g);
        g.close();
        zip.closeEntry();
    }

    private void paged(String sql, long ownerId, Writer<List<Map<String, Object>>> each) throws IOException {
        long after = 0;
        while (true) {
            List<Map<String, Object>> page = clean(jdbc.sql(sql).param("owner", ownerId).param("after", after)
                    .param("page", PAGE).query().listOfRows());
            if (page.isEmpty()) {
                return;
            }
            each.write(page);
            after = ((Number) page.get(page.size() - 1).get("id")).longValue();
        }
    }

    private Map<Object, List<Map<String, Object>>> byMessage(String sql, List<Object> messageIds) {
        return clean(jdbc.sql(sql).param("ids", messageIds).query().listOfRows()).stream()
                .collect(Collectors.groupingBy(row -> row.get("message")));
    }

    private List<Map<String, Object>> rows(String sql, long userId) {
        return clean(jdbc.sql(sql).param("id", userId).query().listOfRows());
    }

    /** Case-sensitive keys (H2 reports plain names in capitals), and times as UTC, which is how they are stored. */
    private static List<Map<String, Object>> clean(List<Map<String, Object>> rows) {
        List<Map<String, Object>> cleaned = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            Map<String, Object> copy = new LinkedHashMap<>();
            row.forEach((name, value) -> copy.put(
                    name.equals(name.toUpperCase(Locale.ROOT)) ? name.toLowerCase(Locale.ROOT) : name,
                    value instanceof Timestamp time
                    ? time.toLocalDateTime().toInstant(ZoneOffset.UTC).toString() : value));
            cleaned.add(copy);
        }
        return cleaned;
    }

    private static List<Map<String, Object>> without(String name, List<Map<String, Object>> rows) {
        rows.forEach(row -> row.remove(name));
        return rows;
    }

    private interface Writer<T> {
        void write(T target) throws IOException;
    }
}
