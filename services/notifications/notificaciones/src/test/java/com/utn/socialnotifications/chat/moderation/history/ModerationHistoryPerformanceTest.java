package com.utn.socialnotifications.chat.moderation.history;

import static org.assertj.core.api.Assertions.assertThat;

import com.utn.socialnotifications.chat.conversation.ArchiveEffect;
import com.utn.socialnotifications.chat.conversation.DirectPlan;
import com.utn.socialnotifications.chat.conversation.RoomAccess;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.support.ChatPostgresIntegrationTest;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The moderation history answers within its budget on a realistic volume (HU 3/20 - T05).
 *
 * <p>The budget is the story's own: a filtered read returns in under two seconds. It is measured on
 * PostgreSQL with the Flyway chain applied, because what is being measured is the plan the database
 * chooses, and the H2 schema the rest of the suite runs on has neither these indexes nor the same
 * planner.</p>
 *
 * <p>The assertion is on the average of several runs after a warm-up, following
 * {@code TriggerRoutingPerfTest}: a single run on a shared CI runner can be slow for reasons that
 * have nothing to do with the query, while an average above the budget means the read is wrong. The
 * measured figures are printed so a reviewer sees the real numbers and not only a green tick.</p>
 *
 * <p>Two seconds is a wide budget at this volume, and on purpose: it is the requirement, not a
 * target. What keeps it true as the table grows is the index, so the indexes are asserted to exist
 * as well. A dropped index would not break the budget on twenty thousand rows and would break it
 * badly on a real one.</p>
 */
@DisplayName("HU 3/20 — Rendimiento del historial de moderación")
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor", "PMD.AvoidDuplicateLiterals",
        "PMD.SystemPrintln", "PMD.JUnitTestsShouldIncludeAssert"})
class ModerationHistoryPerformanceTest extends ChatPostgresIntegrationTest {

    /** The requirement itself: a filtered read answers in under two seconds. */
    private static final double BUDGET_MS = 2000.0;

    /** Incidents seeded before measuring. */
    private static final int INCIDENTS = 20_000;

    /** Distinct courses the incidents are spread over. */
    private static final int COURSES = 50;

    /** Distinct authors the moderated messages are spread over. */
    private static final int AUTHORS = 100;

    /** Runs discarded before measuring, so the first plan and the connection are not timed. */
    private static final int WARM_UP_RUNS = 3;

    /** Runs the reported average is taken from. */
    private static final int MEASURED_RUNS = 10;

    /** Page the backoffice reads. */
    private static final int PAGE_SIZE = 50;

    @Autowired
    private ModerationHistoryService historyService;

    @Autowired
    private ChatChannelRepository channelRepository;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID courseUnderTest;
    private UUID authorUnderTest;

    @BeforeEach
    void seedVolume() {
        if (jdbc.queryForObject("SELECT count(*) FROM chat_incident", Long.class) >= INCIDENTS) {
            resolveProbes();
            return;
        }

        final UUID channelId = UUID.randomUUID();
        final DirectPlan plan = new DirectPlan(RoomKind.GROUP, UUID.randomUUID(), RoomAccess.OPEN,
                ArchiveEffect.RETAIN_UNDER_REGIME, true, true, true);
        channelRepository.saveAndFlush(
                ChatChannel.fromPlan(channelId, "volumen", plan, "perf-" + channelId, Instant.now(), Organizations.ORG_A));

        jdbc.update("""
                INSERT INTO chat_message (id, channel_id, author_id, author_type, author_role, content,
                                          reply_type, is_thread_root, thread_reply_count,
                                          moderation_status, retained, retained_by_incident,
                                          retention_class, created_at)
                SELECT ('10000000-0000-0000-0000-' || lpad(i::text, 12, '0'))::uuid,
                       ?::uuid,
                       ('20000000-0000-0000-0000-' || lpad((i % ?)::text, 12, '0'))::uuid,
                       'USER', 'STUDENT', 'mensaje ' || i,
                       'DIRECT', false, 0, 'BLOCKED', false, false, 'SOCIAL',
                       timestamptz '2026-01-01 00:00:00+00' + (i || ' seconds')::interval
                FROM generate_series(1, ?) AS s(i)
                """, channelId.toString(), AUTHORS, INCIDENTS);

        jdbc.update("""
                INSERT INTO chat_incident (id, course_id, channel_id, origin_message_id,
                                           reason, status, opened_at, organization_id)
                SELECT ('30000000-0000-0000-0000-' || lpad(i::text, 12, '0'))::uuid,
                       ('40000000-0000-0000-0000-' || lpad((i % ?)::text, 12, '0'))::uuid,
                       ?::uuid,
                       ('10000000-0000-0000-0000-' || lpad(i::text, 12, '0'))::uuid,
                       'MODERATION_BLOCK', 'ABIERTO',
                       timestamptz '2026-01-01 00:00:00+00' + (i || ' seconds')::interval,
                       ?::uuid
                FROM generate_series(1, ?) AS s(i)
                """, COURSES, channelId.toString(), Organizations.ORG_A.toString(), INCIDENTS);

        // Without statistics the planner has nothing to choose with and falls back to sequential
        // scans, which would measure the absence of ANALYZE rather than the absence of an index.
        jdbc.execute("ANALYZE chat_message");
        jdbc.execute("ANALYZE chat_incident");

        resolveProbes();
    }

    @Test
    @DisplayName("Los tres índices de la consulta están en el esquema")
    void theIndexesAreInTheSchema() {
        final List<String> indexes = jdbc.queryForList(
                "SELECT indexname FROM pg_indexes WHERE tablename IN ('chat_incident', 'chat_message')",
                String.class);

        assertThat(indexes).contains(
                "idx_chat_incident_course_opened_at",
                "idx_chat_incident_opened_at",
                "idx_chat_message_author");
    }

    @Test
    @DisplayName("Filtrar por curso responde dentro del presupuesto")
    void readingByCourseIsWithinBudget() {
        assertWithinBudget("curso",
                () -> new ModerationHistoryFilter(courseUnderTest, null, null, null));
    }

    @Test
    @DisplayName("Filtrar por usuario responde dentro del presupuesto")
    void readingByUserIsWithinBudget() {
        assertWithinBudget("usuario",
                () -> new ModerationHistoryFilter(null, authorUnderTest, null, null));
    }

    @Test
    @DisplayName("Filtrar por rango de fechas responde dentro del presupuesto")
    void readingByRangeIsWithinBudget() {
        assertWithinBudget("rango", () -> new ModerationHistoryFilter(null, null,
                Instant.parse("2026-01-01T00:00:00Z"), Instant.parse("2026-01-02T00:00:00Z")));
    }

    @Test
    @DisplayName("Los tres filtros combinados responden dentro del presupuesto")
    void readingByEveryFilterIsWithinBudget() {
        assertWithinBudget("combinado", () -> new ModerationHistoryFilter(courseUnderTest, authorUnderTest,
                Instant.parse("2026-01-01T00:00:00Z"), Instant.parse("2026-12-31T00:00:00Z")));
    }

    /**
     * Measures one filter shape and asserts its average against the budget.
     *
     * @param shape name printed with the figure.
     * @param filter supplier of the selection to read.
     */
    private void assertWithinBudget(final String shape, final Supplier<ModerationHistoryFilter> filter) {
        for (int i = 0; i < WARM_UP_RUNS; i++) {
            read(filter.get());
        }

        final long startedAt = System.nanoTime();
        for (int i = 0; i < MEASURED_RUNS; i++) {
            read(filter.get());
        }
        final double averageMs = (System.nanoTime() - startedAt) / 1_000_000.0 / MEASURED_RUNS;

        System.out.printf("historial [%s] sobre %d incidentes: %.1f ms de promedio en %d lecturas%n",
                shape, INCIDENTS, averageMs, MEASURED_RUNS);

        assertThat(averageMs)
                .as("promedio de la lectura filtrada por %s, presupuesto %.0f ms", shape, BUDGET_MS)
                .isLessThan(BUDGET_MS);
    }

    /**
     * Runs one read and materialises its page, so nothing is left lazy and untimed.
     *
     * @param filter selection to read.
     * @return how many records the page carried.
     */
    private int read(final ModerationHistoryFilter filter) {
        return historyService.search(filter, PageRequest.of(0, PAGE_SIZE)).getContent().size();
    }

    /**
     * Picks a course and an author that the seeded volume actually contains.
     */
    private void resolveProbes() {
        courseUnderTest = jdbc.queryForObject(
                "SELECT course_id FROM chat_incident ORDER BY opened_at DESC LIMIT 1", UUID.class);
        authorUnderTest = jdbc.queryForObject(
                "SELECT author_id FROM chat_message ORDER BY created_at DESC LIMIT 1", UUID.class);
    }
}
