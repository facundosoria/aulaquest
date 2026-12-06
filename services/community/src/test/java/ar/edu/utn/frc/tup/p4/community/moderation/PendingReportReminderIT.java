package ar.edu.utn.frc.tup.p4.community.moderation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityEventPublisher;
import ar.edu.utn.frc.tup.p4.community.moderation.repositories.PendingReportReminderRepository;
import ar.edu.utn.frc.tup.p4.community.moderation.services.PendingReportReminderJob;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

class PendingReportReminderIT extends AbstractIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-10-28T12:00:00Z");
    private static final Duration INTERVAL = Duration.ofDays(2);
    private static final String TYPE = "COMMUNITY_REPORTS_PENDING_REMINDER";

    @Autowired
    private PendingReportReminderRepository reminders;

    @Autowired
    private CommunityEventPublisher publisher;

    @Autowired
    private TransactionTemplate transactions;

    private UUID cohortId;
    private UUID moderatorId;
    private UUID postId;

    @BeforeEach
    void setUp() {
        cohortId = UUID.randomUUID();
        moderatorId = UUID.randomUUID();
        postId = UUID.randomUUID();
        UUID forumId = UUID.randomUUID();
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) VALUES (?, ?, ?, ?)",
                cohortId, UUID.randomUUID(), "Community", TestOrganizations.ORGANIZATION_ID);
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId, "General", UUID.randomUUID());
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, title, content_markdown) "
                        + "VALUES (?, ?, ?, ?, 'Records', 'Pregunta')",
                postId, cohortId, forumId, UUID.randomUUID());
        assign(moderatorId, NOW.plus(Duration.ofDays(10)), null);
    }

    private void assign(final UUID userId, final Instant expiresAt, final Instant revokedAt) {
        jdbc.update("INSERT INTO cohort_moderator_assignments (cohort_id, student_user_id, "
                        + "assigned_by_user_id, expires_at, revoked_at) VALUES (?, ?, ?, ?, ?)",
                cohortId, userId, UUID.randomUUID(), timestamp(expiresAt), timestamp(revokedAt));
    }

    private UUID report(final String status, final Instant createdAt) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO content_reports (id, cohort_id, target_type, target_id, reporter_user_id, "
                        + "reason, status, created_at) VALUES (?, ?, 'POST', ?, ?, 'SPAM', ?, ?)",
                id, cohortId, postId, UUID.randomUUID(), status, timestamp(createdAt));
        return id;
    }

    private static Timestamp timestamp(final Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }

    private int runAt(final Instant instant) {
        // A fresh job instance exercises restarts: only the database remembers delivery time.
        PendingReportReminderJob job = new PendingReportReminderJob(
                reminders, publisher, Clock.fixed(instant, ZoneOffset.UTC));
        return transactions.execute(tx -> job.remindPendingReports());
    }

    private int noticeCount() {
        return jdbc.queryForObject("SELECT count(*) FROM outbox_events WHERE event_type = ?", Integer.class, TYPE);
    }

    @Test
    void firstReminderWaitsFortyEightHoursAndCountsAllPendingReports() throws Exception {
        report("PENDING", NOW.minus(INTERVAL).plusSeconds(1));
        assertThat(runAt(NOW)).isZero();
        report("PENDING", NOW.minus(Duration.ofHours(1)));
        report("RESOLVED", NOW.minus(Duration.ofDays(10)));
        report("DISMISSED", NOW.minus(Duration.ofDays(10)));

        assertThat(runAt(NOW.plusSeconds(1))).isEqualTo(1);
        assertThat(noticeCount()).isEqualTo(1);
        JsonNode envelope = new ObjectMapper().readTree(jdbc.queryForObject(
                "SELECT payload::text FROM outbox_events WHERE event_type = ?", String.class, TYPE));
        JsonNode payload = envelope.get("payload");
        assertThat(payload.get("recipient_user_id").asText()).isEqualTo(moderatorId.toString());
        assertThat(payload.get("cohort_id").asText()).isEqualTo(cohortId.toString());
        assertThat(payload.get("pending_count").asInt()).isEqualTo(2);
        assertThat(payload.get("link").asText()).isEqualTo("/courses/" + cohortId + "/community/moderation");
        assertThat(envelope.get("event_version").asInt()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT message_key FROM outbox_events WHERE event_type = ?",
                String.class, TYPE)).isEqualTo(moderatorId.toString());
    }

    @Test
    void oldPendingReportsAreRepeatedOnlyAfterAnotherFortyEightHours() {
        report("PENDING", NOW.minus(INTERVAL));
        assertThat(runAt(NOW)).isEqualTo(1);
        assertThat(runAt(NOW)).isZero();
        assertThat(runAt(NOW.plus(INTERVAL).minusSeconds(1))).isZero();
        assertThat(runAt(NOW.plus(INTERVAL))).isEqualTo(1);
        assertThat(noticeCount()).isEqualTo(2);
    }

    @Test
    void resolvedReportsStopTheRemindersAndNewReportsWaitAgain() {
        UUID reportId = report("PENDING", NOW.minus(INTERVAL));
        assertThat(runAt(NOW)).isEqualTo(1);
        jdbc.update("UPDATE content_reports SET status = 'RESOLVED' WHERE id = ?", reportId);

        assertThat(runAt(NOW.plus(INTERVAL))).isZero();
        report("PENDING", NOW.plus(INTERVAL));
        assertThat(runAt(NOW.plus(INTERVAL))).isZero();
        assertThat(runAt(NOW.plus(INTERVAL.multipliedBy(2)))).isEqualTo(1);
    }

    @Test
    void revokedAndExpiredAssignmentsAreExcludedAndDuplicateAssignmentsDoNotMultiplyTheCount()
            throws Exception {
        report("PENDING", NOW.minus(INTERVAL));
        assign(UUID.randomUUID(), NOW, null);
        assign(UUID.randomUUID(), null, NOW.minusSeconds(1));
        assign(moderatorId, null, null);

        assertThat(runAt(NOW)).isEqualTo(1);
        JsonNode payload = new ObjectMapper().readTree(jdbc.queryForObject(
                "SELECT payload::text FROM outbox_events WHERE event_type = ?", String.class, TYPE)).get("payload");
        assertThat(payload.get("pending_count").asInt()).isEqualTo(1);

        jdbc.update("UPDATE cohort_moderator_assignments SET revoked_at = ? WHERE student_user_id = ?",
                timestamp(NOW.plusSeconds(1)), moderatorId);
        assertThat(runAt(NOW.plus(INTERVAL))).isZero();
    }

    @Test
    void readOnlyCommunityAndCohortWithoutModeratorsDoNotSend() {
        report("PENDING", NOW.minus(INTERVAL));
        jdbc.update("UPDATE cohort_communities SET status = 'READ_ONLY' WHERE cohort_id = ?", cohortId);
        assertThat(runAt(NOW)).isZero();
        jdbc.update("UPDATE cohort_communities SET status = 'ACTIVE' WHERE cohort_id = ?", cohortId);
        jdbc.update("DELETE FROM cohort_moderator_assignments WHERE cohort_id = ?", cohortId);
        assertThat(runAt(NOW)).isZero();
        assertThat(noticeCount()).isZero();
    }

    @Test
    void everyCurrentModeratorReceivesOneReminder() {
        report("PENDING", NOW.minus(INTERVAL));
        UUID second = UUID.randomUUID();
        assign(second, null, null);

        assertThat(runAt(NOW)).isEqualTo(2);
        assertThat(jdbc.queryForList("SELECT message_key FROM outbox_events WHERE event_type = ?",
                String.class, TYPE)).containsExactlyInAnyOrder(moderatorId.toString(), second.toString());
    }

    @Test
    void transactionRollbackAlsoReleasesTheDeliveryClaim() {
        report("PENDING", NOW.minus(INTERVAL));
        assertThatThrownBy(() -> transactions.executeWithoutResult(tx -> {
            assertThat(runAt(NOW)).isEqualTo(1);
            throw new IllegalStateException("Simulated outbox transaction failure");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(noticeCount()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM report_reminder_deliveries", Integer.class)).isZero();
        assertThat(runAt(NOW)).isEqualTo(1);
    }

    @Test
    void simultaneousReplicasOnlyEmitOncePerRecipientAndCohort() throws Exception {
        report("PENDING", NOW.minus(INTERVAL));
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        List<Future<Integer>> results = new ArrayList<>();
        try {
            for (int i = 0; i < 2; i++) {
                results.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    return runAt(NOW);
                }));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            int emitted = 0;
            for (Future<Integer> result : results) {
                emitted += result.get(10, TimeUnit.SECONDS);
            }
            assertThat(emitted).isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
        assertThat(noticeCount()).isEqualTo(1);
    }

    @Test
    void theSameModeratorReceivesIndependentSummariesInEachOrganization() throws Exception {
        UUID firstCohort = cohortId;
        report("PENDING", NOW.minus(INTERVAL));
        UUID other = UUID.randomUUID();
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) "
                + "VALUES (?, ?, 'Otra organización', ?)", other, UUID.randomUUID(),
                TestOrganizations.OTHER_ORGANIZATION_ID);
        cohortId = other;
        assign(moderatorId, null, null);
        report("PENDING", NOW.minus(INTERVAL));
        report("PENDING", NOW.minus(INTERVAL));

        assertThat(runAt(NOW)).isEqualTo(2);
        for (String json : jdbc.queryForList("SELECT payload::text FROM outbox_events", String.class)) {
            JsonNode event = new ObjectMapper().readTree(json);
            boolean first = firstCohort.toString().equals(event.get("payload").get("cohort_id").asText());
            assertThat(event.get("organization_id").asText()).isEqualTo(
                    (first ? TestOrganizations.ORGANIZATION_ID : TestOrganizations.OTHER_ORGANIZATION_ID).toString());
            assertThat(event.get("payload").get("pending_count").asInt()).isEqualTo(first ? 1 : 2);
        }
        assertThat(runAt(NOW)).isZero();
    }

    @Test
    void outboxFailureRollsBackTheClaimAndTheNextRunCanRetry() {
        report("PENDING", NOW.minus(INTERVAL));
        jdbc.execute("ALTER TABLE outbox_events ADD CONSTRAINT reject_reminder_test "
                + "CHECK (event_type <> 'COMMUNITY_REPORTS_PENDING_REMINDER')");
        try {
            assertThatThrownBy(() -> runAt(NOW)).isInstanceOf(RuntimeException.class);
        } finally {
            jdbc.execute("ALTER TABLE outbox_events DROP CONSTRAINT reject_reminder_test");
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM report_reminder_deliveries", Integer.class)).isZero();
        assertThat(runAt(NOW)).isEqualTo(1);
        assertThat(noticeCount()).isEqualTo(1);
    }
}
