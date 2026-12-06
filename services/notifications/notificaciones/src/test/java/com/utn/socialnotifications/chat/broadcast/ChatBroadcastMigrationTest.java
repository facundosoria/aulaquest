package com.utn.socialnotifications.chat.broadcast;

import static org.assertj.core.api.Assertions.assertThat;

import com.utn.socialnotifications.chat.message.crypto.MessageCipher;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@Testcontainers(disabledWithoutDocker = true)
class ChatBroadcastMigrationTest {

    private static final String KEYS = "test:dGVzdC1rZXktZm9yLWNoYXQtZW5jcnlwdGlvbi0zMmI=";

    @Test
    void migratesAnOldCampaignAsTheFirstMessageOfItsThread() {
        try (PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine")) {
            postgres.start();
            final String baseUrl = postgres.getJdbcUrl();
            final String url = baseUrl + (baseUrl.contains("?") ? "&" : "?") + "currentSchema=chat";
            final DriverManagerDataSource dataSource = new DriverManagerDataSource(url,
                    postgres.getUsername(), postgres.getPassword());
            dataSource.setDriverClassName(postgres.getDriverClassName());
            migrate(dataSource, MigrationVersion.fromVersion("112"));

            final JdbcTemplate jdbc = new JdbcTemplate(dataSource);
            final MessageCipher cipher = new MessageCipher(KEYS, "test");
            final UUID campaignId = UUID.randomUUID();
            final UUID sender = UUID.randomUUID();
            final UUID recipient = UUID.randomUUID();
            final UUID course = UUID.randomUUID();
            final Instant now = Instant.parse("2026-10-25T12:00:00Z");
            final String storedBody = cipher.encrypt("Hola", "chat_broadcast:" + campaignId);
            jdbc.update("INSERT INTO chat_broadcast (id, sender_id, name, body, created_at, "
                            + "total_recipients, sent_count, failed_count) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                    campaignId, sender, "Aviso", storedBody, OffsetDateTime.ofInstant(now, ZoneOffset.UTC),
                    1, 1, 0);
            jdbc.update("INSERT INTO chat_broadcast_recipient (id, broadcast_id, user_id, course_id, "
                            + "status) VALUES (?, ?, ?, ?, 'SENT')",
                    UUID.randomUUID(), campaignId, recipient, course);

            migrate(dataSource, MigrationVersion.fromVersion("113"));
            migrate(dataSource, MigrationVersion.fromVersion("114"));
            migrate(dataSource, MigrationVersion.fromVersion("115"));
            migrate(dataSource, MigrationVersion.fromVersion("116"));

            final String migratedBody = jdbc.queryForObject(
                    "SELECT body FROM chat_broadcast_message WHERE broadcast_id = ?", String.class, campaignId);
            assertThat(cipher.decrypt(migratedBody, "chat_broadcast:" + campaignId)).isEqualTo("Hola");
            assertThat(jdbc.queryForObject(
                    "SELECT broadcast_message_id FROM chat_broadcast_recipient WHERE broadcast_id = ?",
                    UUID.class, campaignId)).isNotNull();
            assertThat(jdbc.queryForObject("SELECT request_id FROM chat_broadcast WHERE id = ?", String.class,
                    campaignId)).isNull();
            assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM information_schema.table_constraints
                    WHERE table_schema = 'chat' AND constraint_name = 'ck_chat_broadcast_recipient_status'
                    """, Integer.class)).isEqualTo(1);
            assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM information_schema.columns
                    WHERE table_schema = 'chat' AND table_name = 'chat_message_request'
                      AND column_name = 'notified_at'
                    """, Integer.class)).isEqualTo(1);
        }
    }

    private static void migrate(final DriverManagerDataSource dataSource, final MigrationVersion target) {
        Flyway.configure()
                .dataSource(dataSource)
                .schemas("chat")
                .defaultSchema("chat")
                .target(target)
                .load()
                .migrate();
    }
}
