package com.emailmessenger.repository;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** V43 on a database that already holds two users' mail with the same person. */
class ParticipantsPerOwnerMigrationTest {

    private final DriverManagerDataSource dataSource = new DriverManagerDataSource(
            "jdbc:h2:mem:v43;DB_CLOSE_DELAY=-1", "sa", "");
    private final JdbcTemplate jdbc = new JdbcTemplate(dataSource);

    @Test
    void splitsSharedParticipantsAndRepointsMessages() {
        migrateTo("42");
        for (int u = 1; u <= 2; u++) {
            jdbc.update("INSERT INTO users (id, email, password_hash) VALUES (?, ?, 'h')", u, "u" + u + "@x.com");
            jdbc.update("INSERT INTO email_threads (id, owner_id, subject) VALUES (?, ?, 's')", u * 10, u);
        }
        jdbc.update("INSERT INTO participants (id, email, display_name) VALUES "
                + "(1001, 'ada@acme.com', 'Ada'), (1002, 'bob@acme.com', NULL), (1003, 'unused@acme.com', 'Unused')");
        jdbc.update("INSERT INTO messages (id, thread_id, sender_id, sent_at) VALUES "
                + "(100, 10, 1001, CURRENT_TIMESTAMP), (101, 10, 1002, CURRENT_TIMESTAMP), "
                + "(200, 20, 1001, CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO message_recipients (message_id, participant_id, recipient_type) VALUES "
                + "(100, 1002, 'TO'), (200, 1002, 'CC'), (200, 1001, 'TO')");

        migrateTo("43");

        assertThat(jdbc.queryForList("SELECT owner_id || ' ' || email FROM participants ORDER BY 1", String.class))
                .containsExactly("1 ada@acme.com", "1 bob@acme.com", "2 ada@acme.com", "2 bob@acme.com");
        List<String> senders = jdbc.queryForList("""
                SELECT m.id || ' ' || p.owner_id || ' ' || p.email FROM messages m
                JOIN participants p ON p.id = m.sender_id ORDER BY m.id""", String.class);
        assertThat(senders).containsExactly("100 1 ada@acme.com", "101 1 bob@acme.com", "200 2 ada@acme.com");
        List<String> recipients = jdbc.queryForList("""
                SELECT r.message_id || ' ' || p.owner_id || ' ' || p.email FROM message_recipients r
                JOIN participants p ON p.id = r.participant_id ORDER BY 1""", String.class);
        assertThat(recipients).containsExactly("100 1 bob@acme.com", "200 2 ada@acme.com", "200 2 bob@acme.com");
    }

    private void migrateTo(String version) {
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration")
                .target(version).load().migrate();
    }
}
