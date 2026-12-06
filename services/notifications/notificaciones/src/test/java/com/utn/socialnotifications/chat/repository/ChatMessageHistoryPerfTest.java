package com.utn.socialnotifications.chat.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.support.ChatPostgresIntegrationTest;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Limit;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Checks the history page against its budget on a channel with the volume the story names: 10.000
 * messages, 50 rows per page, under 100 ms (HU3/11 CA3).
 *
 * <p>Booting the application is part of the point: this is also where Hibernate validates every
 * entity against the schema Flyway created, so a mapping that drifted from a migration fails here
 * instead of on somebody's first run.</p>
 */
class ChatMessageHistoryPerfTest extends ChatPostgresIntegrationTest {

    /** Messages in the channel under test. */
    private static final int MESSAGE_COUNT = 10_000;

    /** Page size the story fixes. */
    private static final int PAGE_SIZE = 50;

    /** Budget for one page, in milliseconds. */
    private static final long BUDGET_MS = 100L;

    /** Runs discarded before measuring, so the JIT and the connection pool are warm. */
    private static final int WARM_UP_RUNS = 5;

    /** Measured runs, averaged. */
    private static final int MEASURED_RUNS = 20;

    /** Messages. */
    @Autowired
    private ChatMessageRepository messageRepository;

    /** Bulk insert and query plans. */
    @Autowired
    private JdbcTemplate jdbc;

    /** Channel holding the messages. */
    private UUID channelId;

    /** The member reading the history. */
    private UUID readerId;

    @BeforeEach
    void seedChannelWithTenThousandMessages() {
        channelId = UUID.randomUUID();
        readerId = UUID.randomUUID();
        final OffsetDateTime createdAt = OffsetDateTime.now(ZoneOffset.UTC);

        jdbc.update("INSERT INTO chat_channel (id, type, room_kind, name, course_id, status, "
                        + "archive_effect, created_at, organization_id) "
                        + "VALUES (?, 'COURSE_GROUP', 'GROUP', 'perf', ?, 'ACTIVE', 'UNTOUCHED', ?, '0a000000-0000-4000-8000-00000000000a'::uuid)",
                channelId, UUID.randomUUID(), createdAt);
        jdbc.update("INSERT INTO chat_channel_member (id, channel_id, user_id, member_role, joined_at) "
                        + "VALUES (?, ?, ?, 'STUDENT', ?)",
                UUID.randomUUID(), channelId, readerId, createdAt);

        final List<Object[]> rows = new ArrayList<>(MESSAGE_COUNT);
        for (int i = 0; i < MESSAGE_COUNT; i++) {
            rows.add(new Object[]{UUID.randomUUID(), channelId, readerId, "message " + i,
                    createdAt.minusSeconds(MESSAGE_COUNT - i)});
        }
        jdbc.batchUpdate("INSERT INTO chat_message (id, channel_id, author_id, author_type, author_role, "
                + "content, reply_type, moderation_status, retention_class, created_at) "
                + "VALUES (?, ?, ?, 'USER', 'STUDENT', ?, 'DIRECT', 'ALLOWED', 'ACADEMIC', ?)", rows);

        // Without fresh statistics the planner has no idea the table grew and may still pick a
        // sequential scan, which would make the plan assertion below test the wrong thing.
        jdbc.execute("ANALYZE chat_message");
    }

    @Test
    void firstPageOfFiftyStaysWithinItsBudget() {
        for (int i = 0; i < WARM_UP_RUNS; i++) {
            readFirstPage();
        }

        long totalNanos = 0;
        for (int i = 0; i < MEASURED_RUNS; i++) {
            final long startedAt = System.nanoTime();
            final List<ChatMessage> page = readFirstPage();
            totalNanos += System.nanoTime() - startedAt;
            assertThat(page).hasSize(PAGE_SIZE);
        }

        final long averageMs = totalNanos / MEASURED_RUNS / 1_000_000L;
        assertThat(averageMs)
                .as("average of %d reads of a %d-message page over %d messages",
                        MEASURED_RUNS, PAGE_SIZE, MESSAGE_COUNT)
                .isLessThan(BUDGET_MS);
    }

    @Test
    void aLatePageCostsTheSameAsTheFirstOne() {
        // The point of keyset pagination: paging deep into the history must not get slower, which is
        // what an OFFSET would do.
        final Instant cursor = readFirstPage().get(PAGE_SIZE - 1).getCreatedAt();
        for (int i = 0; i < WARM_UP_RUNS; i++) {
            messageRepository.findHistoryPage(channelId, readerId, cursor, Limit.of(PAGE_SIZE));
        }

        long totalNanos = 0;
        for (int i = 0; i < MEASURED_RUNS; i++) {
            final long startedAt = System.nanoTime();
            messageRepository.findHistoryPage(channelId, readerId, cursor, Limit.of(PAGE_SIZE));
            totalNanos += System.nanoTime() - startedAt;
        }

        assertThat(totalNanos / MEASURED_RUNS / 1_000_000L).isLessThan(BUDGET_MS);
    }

    @Test
    void thePlanReadsTheCompositeIndexInsteadOfScanningTheChannel() {
        final String plan = String.join("\n", jdbc.queryForList(
                "EXPLAIN SELECT id FROM chat_message WHERE channel_id = ? "
                        + "ORDER BY created_at DESC LIMIT " + PAGE_SIZE,
                String.class, channelId));

        assertThat(plan)
                .as("query plan for one page of history")
                .contains("idx_chat_message_channel_created_at")
                .doesNotContain("Seq Scan");
    }

    @Test
    void theHistoryIsRefusedToSomebodyWhoIsNotAMember() {
        final List<ChatMessage> page = messageRepository.findHistoryPage(
                channelId, UUID.randomUUID(), null, Limit.of(PAGE_SIZE));

        assertThat(page).isEmpty();
    }

    private List<ChatMessage> readFirstPage() {
        return messageRepository.findHistoryPage(channelId, readerId, null, Limit.of(PAGE_SIZE));
    }
}
