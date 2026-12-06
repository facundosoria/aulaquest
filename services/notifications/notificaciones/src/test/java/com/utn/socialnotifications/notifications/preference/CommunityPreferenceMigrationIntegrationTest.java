package com.utn.socialnotifications.notifications.preference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.utn.socialnotifications.support.PostgresIntegrationTest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * V135 on PostgreSQL: whoever had silenced Sistema keeps community notices silenced under Comunidad,
 * and a Telegram/Discord subscription to SYSTEM gains COMMUNITY. The script is idempotent and U135
 * undoes it.
 */
@SuppressWarnings("PMD.CommentSize")
class CommunityPreferenceMigrationIntegrationTest extends PostgresIntegrationTest {

    private static final String MIGRATION = "db/migration/V135__community_preference_category.sql";
    private static final String ROLLBACK = "db/rollback/U135__community_preference_category.sql";
    private static final Timestamp MOMENT = Timestamp.from(Instant.parse("2026-10-30T12:00:00Z"));

    @Autowired
    private JdbcTemplate jdbc;

    private final UUID silenced = UUID.randomUUID();
    private final UUID custom = UUID.randomUUID();
    private final UUID linked = UUID.randomUUID();
    private final UUID other = UUID.randomUUID();

    @AfterEach
    void cleanUp() {
        for (UUID user : List.of(silenced, custom, linked, other)) {
            jdbc.update("DELETE FROM notification_preferences WHERE user_id = ?", user);
            jdbc.update("DELETE FROM notification_channel_preferences WHERE user_id = ?", user);
            jdbc.update("DELETE FROM user_external_account WHERE user_id = ?", user);
        }
    }

    @Test
    void copiesSistemaToComunidadAndSubscribesSystemAccountsToCommunity() throws IOException {
        seed();

        run(MIGRATION);

        assertMigrated();
    }

    @Test
    void runningItTwiceChangesNothingMore() throws IOException {
        seed();

        run(MIGRATION);
        run(MIGRATION);

        assertMigrated();
    }

    @Test
    void theRollbackRemovesComunidadAndCommunity() throws IOException {
        seed();
        run(MIGRATION);

        run(ROLLBACK);

        assertEquals(0, count("notification_preferences", "COMUNIDAD"));
        assertEquals(0, count("notification_channel_preferences", "COMUNIDAD"));
        assertEquals("SYSTEM,CHALLENGES", telegram(linked));
        assertEquals("SYSTEM", discord(linked));
        assertEquals("CHAT", telegram(other));
        assertNull(discord(other));
    }

    private void seed() {
        preference(silenced, "SISTEMA", false);
        channel(silenced, "SISTEMA", "TELEGRAM", false);
        channel(silenced, "SISTEMA", "IN_APP", true);
        preference(custom, "SISTEMA", false);
        preference(custom, "COMUNIDAD", true);
        account(linked, "SYSTEM,CHALLENGES", "SYSTEM");
        account(other, "CHAT", null);
    }

    private void assertMigrated() {
        assertEquals(Boolean.FALSE, enabled(silenced));
        assertEquals(Boolean.TRUE, enabled(custom));
        assertEquals(Map.of("TELEGRAM", false, "IN_APP", true), channels(silenced));
        assertEquals(2, count("notification_preferences", "COMUNIDAD"));
        assertEquals("SYSTEM,CHALLENGES,COMMUNITY", telegram(linked));
        assertEquals("SYSTEM,COMMUNITY", discord(linked));
        assertEquals("CHAT", telegram(other));
        assertNull(discord(other));
    }

    private void preference(final UUID user, final String category, final boolean enabled) {
        jdbc.update("INSERT INTO notification_preferences "
                + "(user_id, category, enabled, sound_enabled, chat_sound_enabled, updated_at) "
                + "VALUES (?, ?, ?, true, true, ?)", user, category, enabled, MOMENT);
    }

    private void channel(final UUID user, final String category, final String channel, final boolean enabled) {
        jdbc.update("INSERT INTO notification_channel_preferences (user_id, category, channel, enabled, updated_at) "
                + "VALUES (?, ?, ?, ?, ?)", user, category, channel, enabled, MOMENT);
    }

    private void account(final UUID user, final String telegram, final String discord) {
        jdbc.update("INSERT INTO user_external_account "
                + "(user_id, telegram_categories, discord_categories, linked_at, updated_at) "
                + "VALUES (?, ?, ?, ?, ?)", user, telegram, discord, MOMENT, MOMENT);
    }

    private Boolean enabled(final UUID user) {
        return jdbc.queryForObject("SELECT enabled FROM notification_preferences "
                + "WHERE user_id = ? AND category = 'COMUNIDAD'", Boolean.class, user);
    }

    private Map<String, Boolean> channels(final UUID user) {
        return jdbc.queryForList("SELECT channel, enabled FROM notification_channel_preferences "
                + "WHERE user_id = ? AND category = 'COMUNIDAD'", user).stream()
                .collect(Collectors.toMap(row -> (String) row.get("channel"), row -> (Boolean) row.get("enabled")));
    }

    private int count(final String table, final String category) {
        Integer total = jdbc.queryForObject("SELECT count(*) FROM " + table
                + " WHERE category = ? AND user_id IN (?, ?, ?, ?)",
                Integer.class, category, silenced, custom, linked, other);
        return total == null ? 0 : total;
    }

    private String telegram(final UUID user) {
        return jdbc.queryForObject("SELECT telegram_categories FROM user_external_account WHERE user_id = ?",
                String.class, user);
    }

    private String discord(final UUID user) {
        return jdbc.queryForObject("SELECT discord_categories FROM user_external_account WHERE user_id = ?",
                String.class, user);
    }

    private void run(final String path) throws IOException {
        String script = new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8);
        for (String statement : script.split(";")) {
            String sql = statement.lines()
                    .filter(line -> !line.trim().startsWith("--"))
                    .collect(Collectors.joining("\n"));
            if (!sql.isBlank()) {
                jdbc.execute(sql);
            }
        }
    }
}
