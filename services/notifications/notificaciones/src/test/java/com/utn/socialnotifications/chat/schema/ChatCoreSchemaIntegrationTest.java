package com.utn.socialnotifications.chat.schema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Verifies the chat module's Flyway chain against a real PostgreSQL: that the whole schema is
 * created by the migrations from an empty database (HU3/11 CA1), that the four channel types share
 * one table (CA2), and that the invariants the migration declares are enforced by the database
 * rather than only by code.
 *
 * <p>This test runs Flyway directly instead of booting the application, on purpose. What is under
 * test is the migration chain, so it must not also depend on the entity mapping being in step with
 * it: when an entity and the schema disagree, the failure has to be reported by the test that
 * covers that, and say so, instead of making every schema assertion fail with a context error.</p>
 */
@Testcontainers(disabledWithoutDocker = true)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ChatCoreSchemaIntegrationTest {

    /** Channel types the single channel table has to hold. */
    private static final List<String> CHANNEL_TYPES =
            List.of("COURSE_GROUP", "STUDENT_DIRECT", "TEACHER_DIRECT", "SUPPORT", "DIRECT", "FRIEND_GROUP");

    /** Empty PostgreSQL the whole chain is applied to. */
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");

    /** JDBC access to the migrated schema. */
    private JdbcTemplate jdbc;

    @BeforeAll
    void migrateFromAnEmptyDatabase() {
        if (!POSTGRES.isRunning()) {
            POSTGRES.start();
        }
        // currentSchema on the URL, not "SET search_path": DriverManagerDataSource hands out a new
        // connection per statement, so a session-level setting would be gone by the next query.
        final String baseUrl = POSTGRES.getJdbcUrl();
        final String url = baseUrl + (baseUrl.contains("?") ? "&" : "?") + "currentSchema=chat";
        final DriverManagerDataSource dataSource =
                new DriverManagerDataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword());
        dataSource.setDriverClassName(POSTGRES.getDriverClassName());
        Flyway.configure()
                .dataSource(dataSource)
                .schemas("chat")
                .defaultSchema("chat")
                .createSchemas(true)
                .locations("classpath:db/migration")
                .load()
                .migrate();
        this.jdbc = new JdbcTemplate(dataSource);
    }

    @Test
    void flywayCreatesEveryTableOfTheChain() {
        assertThat(tableNames()).contains(
                "chat_channel",
                "chat_channel_member",
                "chat_message",
                "chat_message_receipt",
                "chat_outbox_event",
                "chat_moderation_incident");
    }

    @Test
    void theLegacyScaffoldTablesAreGone() {
        assertThat(tableNames()).doesNotContain("chat_rooms", "chat_memberships", "chat_messages");
    }

    @Test
    void theMandatoryIndexesExist() {
        assertThat(indexNames()).contains(
                "idx_chat_message_channel_created_at",
                "idx_chat_message_parent",
                "uk_chat_channel_member_active",
                "uk_chat_message_client_id");
    }

    @Test
    void theFourChannelTypesLiveInOneTable() {
        // Counting only the rows this test inserted: the class shares one database across tests, so
        // a global count would depend on which test ran first.
        final List<UUID> inserted = CHANNEL_TYPES.stream().map(this::insertChannel).toList();

        final Integer distinctTypes = jdbc.queryForObject(
                "SELECT count(DISTINCT type) FROM chat_channel WHERE id IN (?, ?, ?, ?, ?, ?)",
                Integer.class,
                inserted.get(0), inserted.get(1), inserted.get(2), inserted.get(3),
                inserted.get(4), inserted.get(5));

        assertThat(distinctTypes).isEqualTo(CHANNEL_TYPES.size());
    }

    @Test
    void anUnknownChannelTypeIsRejected() {
        assertThatThrownBy(() -> insertChannel("CHAT_ROOM"))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void aKindThatDoesNotMatchTheTypeIsRejected() {
        // The two columns say the same thing at different granularity, so the database refuses to
        // store a pair that disagrees rather than leaving the API to return whichever it reads.
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO chat_channel (id, type, room_kind, name, course_id, status, "
                        + "archive_effect, created_at, organization_id) "
                        + "VALUES (?, 'SUPPORT', 'STUDENT_PAIR', 'mismatch', NULL, 'ACTIVE', "
                        + "'UNTOUCHED', ?, '0a000000-0000-4000-8000-00000000000a'::uuid)",
                UUID.randomUUID(), OffsetDateTime.now(ZoneOffset.UTC)))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void anAdminChannelIsStillAnAdminChannelWhenItIsReadBack() {
        final UUID channelId = UUID.randomUUID();
        jdbc.update("INSERT INTO chat_channel (id, type, room_kind, name, course_id, status, "
                        + "archive_effect, created_at, organization_id) "
                        + "VALUES (?, 'SUPPORT', 'ADMIN_DIRECT', 'admin', NULL, 'ACTIVE', "
                        + "'UNTOUCHED', ?, '0a000000-0000-4000-8000-00000000000a'::uuid)",
                channelId, OffsetDateTime.now(ZoneOffset.UTC));

        assertThat(jdbc.queryForObject(
                "SELECT room_kind FROM chat_channel WHERE id = ?", String.class, channelId))
                .isEqualTo("ADMIN_DIRECT");
    }

    @Test
    void aCourseGroupChannelWithoutACourseIsRejected() {
        final UUID channelId = UUID.randomUUID();
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO chat_channel (id, type, room_kind, name, course_id, status, archive_effect, created_at, "
                        + "organization_id) "
                        + "VALUES (?, 'COURSE_GROUP', 'GROUP', 'group', NULL, 'ACTIVE', 'UNTOUCHED', ?, '0a000000-0000-4000-8000-00000000000a'::uuid)",
                channelId, OffsetDateTime.now(ZoneOffset.UTC)))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void whatWasSaidCannotBeChanged() {
        final UUID channelId = insertChannel("STUDENT_DIRECT");
        final UUID messageId = insertMessage(channelId, "the original text");

        assertThatThrownBy(() -> jdbc.update(
                "UPDATE chat_message SET content = 'edited' WHERE id = ?", messageId))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("immutable");

        assertThat(jdbc.queryForObject(
                "SELECT content FROM chat_message WHERE id = ?", String.class, messageId))
                .isEqualTo("the original text");
    }

    @Test
    void moderationAndThreadCountersStayWritable() {
        final UUID channelId = insertChannel("STUDENT_DIRECT");
        final UUID messageId = insertMessage(channelId, "under moderation");

        // The point of freezing columns instead of the whole row: this is the moderation pipeline
        // and the thread counter doing their job, and an append-only trigger would reject it.
        jdbc.update("UPDATE chat_message SET moderation_status = 'PENDING' WHERE id = ?", messageId);
        jdbc.update("UPDATE chat_message SET moderation_status = 'BLOCKED', retained = TRUE WHERE id = ?",
                messageId);
        jdbc.update("UPDATE chat_message SET thread_reply_count = 1, is_thread_root = TRUE WHERE id = ?",
                messageId);

        assertThat(jdbc.queryForObject(
                "SELECT moderation_status FROM chat_message WHERE id = ?", String.class, messageId))
                .isEqualTo("BLOCKED");
    }

    @Test
    void aSecondActiveMembershipForTheSamePairIsRejected() {
        final UUID channelId = insertChannel("STUDENT_DIRECT");
        final UUID userId = UUID.randomUUID();
        insertMember(channelId, userId, null);

        assertThatThrownBy(() -> insertMember(channelId, userId, null))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void someoneWhoLeftCanBeAddedBackWithoutLosingTheOldRow() {
        final UUID channelId = insertChannel("STUDENT_DIRECT");
        final UUID userId = UUID.randomUUID();
        insertMember(channelId, userId, OffsetDateTime.now(ZoneOffset.UTC));
        insertMember(channelId, userId, null);

        final Integer rows = jdbc.queryForObject(
                "SELECT count(*) FROM chat_channel_member WHERE channel_id = ? AND user_id = ?",
                Integer.class, channelId, userId);

        assertThat(rows).isEqualTo(2);
    }

    @Test
    void aReplyCannotPointAtAnotherChannelsMessage() {
        final UUID firstChannel = insertChannel("STUDENT_DIRECT");
        final UUID otherChannel = insertChannel("TEACHER_DIRECT");
        final UUID parentElsewhere = insertMessage(otherChannel, "parent in another channel");

        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO chat_message (id, channel_id, author_id, author_type, author_role, content, "
                        + "parent_message_id, reply_type, retention_class, created_at) "
                        + "VALUES (?, ?, ?, 'USER', 'STUDENT', 'reply', ?, 'THREAD_REPLY', 'ACADEMIC', ?)",
                UUID.randomUUID(), firstChannel, UUID.randomUUID(), parentElsewhere, OffsetDateTime.now(ZoneOffset.UTC)))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("is not in channel");
    }

    @Test
    void aThreadReplyWithoutAParentIsRejected() {
        final UUID channelId = insertChannel("STUDENT_DIRECT");

        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO chat_message (id, channel_id, author_id, author_type, author_role, content, "
                        + "reply_type, retention_class, created_at) "
                        + "VALUES (?, ?, ?, 'USER', 'STUDENT', 'orphan reply', 'THREAD_REPLY', 'ACADEMIC', ?)",
                UUID.randomUUID(), channelId, UUID.randomUUID(), OffsetDateTime.now(ZoneOffset.UTC)))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void theSameClientMessageIdCannotBeStoredTwiceInAChannel() {
        final UUID channelId = insertChannel("STUDENT_DIRECT");
        final UUID authorId = UUID.randomUUID();
        insertMessageWithClientId(channelId, authorId, "sent once");

        assertThatThrownBy(() -> insertMessageWithClientId(channelId, authorId, "sent twice"))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void aMessageReadBeforeItWasDeliveredIsRejected() {
        final UUID channelId = insertChannel("STUDENT_DIRECT");
        final UUID messageId = insertMessage(channelId, "receipt order");

        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO chat_message_receipt (message_id, user_id, delivered_at, read_at) "
                        + "VALUES (?, ?, NULL, ?)",
                messageId, UUID.randomUUID(), OffsetDateTime.now(ZoneOffset.UTC)))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void anOutboxRowCannotClaimToBePublishedWithoutATimestamp() {
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO chat_outbox_event (outbox_id, event_id, event_type, aggregate_type, "
                        + "aggregate_id, destination_topic, payload, status, created_at, published_at) "
                        + "VALUES (?, ?, 'CHAT_MESSAGE_SENT', 'chat_message', ?, 'chat.events', '{}', "
                        + "'PUBLISHED', ?, NULL)",
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), OffsetDateTime.now(ZoneOffset.UTC)))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void theSameDomainEventCannotBeQueuedTwice() {
        final UUID eventId = UUID.randomUUID();
        insertOutboxEvent(eventId);

        assertThatThrownBy(() -> insertOutboxEvent(eventId))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void v136AddsMultilingualSuspectTerms() {
        final List<String> newSuspectTerms = List.of(
                "connard", "connasse", "salaud", "enfoire", "encule", "abruti", "cretin",
                "trou du cul", "fils de pute", "pauvre con",
                "arschloch", "vollidiot", "drecksack", "wichser", "hurensohn", "missgeburt",
                "dummkopf", "schwachkopf", "mistkerl", "schei kerl",
                "stronzo", "coglione", "deficiente", "testa di cazzo", "figlio di puttana",
                "pezzo di merda", "bastardo", "imbecille", "rompicoglioni");
        final String newTermsPlaceholders = placeholders(newSuspectTerms.size());

        final List<String> storedTerms = jdbc.queryForList(
                "SELECT term FROM chat_moderation_dictionary "
                        + "WHERE category = 'SUSPECT' AND is_regex = FALSE "
                        + "AND term IN (" + newTermsPlaceholders + ")",
                String.class,
                newSuspectTerms.toArray());

        assertThat(storedTerms).containsExactlyInAnyOrderElementsOf(newSuspectTerms);
        assertThat(jdbc.queryForObject(
                "SELECT category FROM chat_moderation_dictionary WHERE term = 'cretino'", String.class))
                .isEqualTo("EXPLICIT");
    }

    /**
     * The kind the conversation policy would have decided for a channel of this type. SUPPORT keeps
     * both STAFF and ADMIN_DIRECT, so the one picked here is arbitrary.
     *
     * @param type channel type.
     * @return a kind the coherence constraint accepts for it.
     */
    private String roomKindOf(final String type) {
        return switch (type) {
            case "COURSE_GROUP" -> "GROUP";
            case "STUDENT_DIRECT" -> "STUDENT_PAIR";
            case "TEACHER_DIRECT" -> "STUDENT_TEACHER";
            case "DIRECT" -> "DIRECT";
            case "FRIEND_GROUP" -> "FRIEND_GROUP";
            default -> "STAFF";
        };
    }

    private List<String> tableNames() {
        return jdbc.queryForList(
                "SELECT table_name FROM information_schema.tables WHERE table_schema = 'chat'",
                String.class);
    }

    private List<String> indexNames() {
        return jdbc.queryForList(
                "SELECT indexname FROM pg_indexes WHERE schemaname = 'chat'", String.class);
    }

    private String placeholders(final int count) {
        return String.join(", ", java.util.Collections.nCopies(count, "?"));
    }

    private UUID insertChannel(final String type) {
        final UUID channelId = UUID.randomUUID();
        jdbc.update("INSERT INTO chat_channel (id, type, room_kind, name, course_id, status, "
                        + "archive_effect, created_at, organization_id) "
                        + "VALUES (?, ?, ?, ?, ?, 'ACTIVE', 'UNTOUCHED', ?, '0a000000-0000-4000-8000-00000000000a'::uuid)",
                channelId, type, roomKindOf(type), "channel " + type, UUID.randomUUID(),
                OffsetDateTime.now(ZoneOffset.UTC));
        return channelId;
    }

    private UUID insertMessage(final UUID channelId, final String content) {
        final UUID messageId = UUID.randomUUID();
        jdbc.update("INSERT INTO chat_message (id, channel_id, author_id, author_type, author_role, "
                        + "content, reply_type, retention_class, created_at) "
                        + "VALUES (?, ?, ?, 'USER', 'STUDENT', ?, 'DIRECT', 'ACADEMIC', ?)",
                messageId, channelId, UUID.randomUUID(), content, OffsetDateTime.now(ZoneOffset.UTC));
        return messageId;
    }

    private void insertMessageWithClientId(final UUID channelId, final UUID authorId, final String content) {
        jdbc.update("INSERT INTO chat_message (id, channel_id, author_id, author_type, author_role, "
                        + "content, reply_type, client_message_id, retention_class, created_at) "
                        + "VALUES (?, ?, ?, 'USER', 'STUDENT', ?, 'DIRECT', 'client-1', 'ACADEMIC', ?)",
                UUID.randomUUID(), channelId, authorId, content, OffsetDateTime.now(ZoneOffset.UTC));
    }

    private void insertMember(final UUID channelId, final UUID userId, final OffsetDateTime leftAt) {
        jdbc.update("INSERT INTO chat_channel_member (id, channel_id, user_id, member_role, joined_at, left_at) "
                        + "VALUES (?, ?, ?, 'STUDENT', ?, ?)",
                UUID.randomUUID(), channelId, userId, OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(60), leftAt);
    }

    private void insertOutboxEvent(final UUID eventId) {
        jdbc.update("INSERT INTO chat_outbox_event (outbox_id, event_id, event_type, aggregate_type, "
                        + "aggregate_id, destination_topic, payload, status, created_at) "
                        + "VALUES (?, ?, 'CHAT_MESSAGE_SENT', 'chat_message', ?, 'chat.events', '{}', "
                        + "'PENDING', ?)",
                UUID.randomUUID(), eventId, UUID.randomUUID(), OffsetDateTime.now(ZoneOffset.UTC));
    }
}
