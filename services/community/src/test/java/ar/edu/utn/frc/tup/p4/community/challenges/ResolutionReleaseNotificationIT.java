package ar.edu.utn.frc.tup.p4.community.challenges;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.challenges.services.ChallengeReleaseService;
import ar.edu.utn.frc.tup.p4.community.challenges.services.ChallengeReleaseRecorder;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.AdminUpdateCommunityStatusRequest;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.AdminCommunityService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortCommunityService;
import ar.edu.utn.frc.tup.p4.community.integration.roadmap.ChallengeWindow;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class ResolutionReleaseNotificationIT extends AbstractIntegrationTest {

    private static final String TYPE = "COMMUNITY_CHALLENGE_RESOLUTIONS_RELEASED";
    @Autowired private ChallengeReleaseService releases;
    @Autowired private ChallengeReleaseRecorder recorder;
    @Autowired private CohortCommunityService communities;
    @Autowired private AdminCommunityService adminCommunities;
    private final ObjectMapper mapper = new ObjectMapper();
    private UUID cohort;
    private UUID challenge;
    private UUID post;
    private UUID first;
    private UUID second;

    @BeforeEach
    void seed() {
        cohort = UUID.randomUUID();
        challenge = UUID.randomUUID();
        post = UUID.randomUUID();
        first = UUID.randomUUID();
        second = UUID.randomUUID();
        UUID forum = UUID.randomUUID();
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) VALUES (?, ?, 'D18', ?)",
                cohort, UUID.randomUUID(), TestOrganizations.ORGANIZATION_ID);
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, 'Resoluciones', ?)",
                forum, cohort, first);
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, post_type, challenge_id, title, content_markdown) "
                + "VALUES (?, ?, ?, ?, 'CHALLENGE_RESOLUTION', ?, 'Solución de listas', 'Contenido')",
                post, cohort, forum, first, challenge);
        completed(first, TestOrganizations.ORGANIZATION_ID, challenge);
        completed(second, TestOrganizations.ORGANIZATION_ID, challenge);
        completed(UUID.randomUUID(), UUID.randomUUID(), challenge);
        completed(UUID.randomUUID(), TestOrganizations.ORGANIZATION_ID, UUID.randomUUID());
        window(Instant.now().minusSeconds(60));
        when(challengeClientPort.openAttemptCount(any(), any(), any())).thenAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return 0L;
        });
    }

    private void completed(UUID user, UUID organization, UUID challengeId) {
        jdbc.update("INSERT INTO challenge_closures (user_id, challenge_id, cohort_id, organization_id, closed_at, source_event_type) "
                + "VALUES (?, ?, ?, ?, now(), 'CHALLENGE_COMPLETED')", user, challengeId, cohort, organization);
    }

    private void window(Instant until) {
        when(roadmapClient.findWindow(any(), any(), eq(TestOrganizations.ORGANIZATION_ID))).thenAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return Optional.of(new ChallengeWindow(challenge, cohort,
                    OffsetDateTime.now().minusDays(1), OffsetDateTime.ofInstant(until, ZoneOffset.UTC)));
        });
    }

    private List<String> notices() {
        return jdbc.queryForList("SELECT payload::text FROM outbox_events WHERE event_type = ? AND payload->'payload'->>'challenge_id' = ?",
                String.class, TYPE, challenge.toString());
    }

    private void assertTwoNotices(String destination) throws Exception {
        List<String> events = notices();
        assertThat(events).hasSize(2);
        var recipients = new java.util.HashSet<String>();
        for (String raw : events) {
            var event = mapper.readTree(raw);
            assertThat(event.path("organization_id").asText()).isEqualTo(TestOrganizations.ORGANIZATION_ID.toString());
            var payload = event.path("payload");
            recipients.add(payload.path("recipient_user_id").asText());
            assertThat(payload.path("cohort_id").asText()).isEqualTo(cohort.toString());
            assertThat(payload.path("link").asText()).isEqualTo(destination);
            assertThat(payload.has("content_markdown")).isFalse();
        }
        assertThat(recipients).containsExactlyInAnyOrder(first.toString(), second.toString());
    }

    @Test
    void globalReleaseNotifiesOnlyCompletedStudentsOfItsChallengeAndOrganization() throws Exception {
        assertThat(releases.isReleased(cohort, challenge)).isTrue();
        assertTwoNotices("/courses/" + cohort + "/community/posts/" + post);
    }

    @Test
    void anOpenAttemptKeepsEverybodyLockedAndSilent() {
        when(challengeClientPort.openAttemptCount(any(), any(), any())).thenReturn(1L);
        assertThat(releases.isReleased(cohort, challenge)).isFalse();
        assertThat(notices()).isEmpty();
    }

    @Test
    void anOpenWindowKeepsEverybodyLockedAndSilent() {
        window(Instant.now().plusSeconds(3600));
        assertThat(releases.isReleased(cohort, challenge)).isFalse();
        assertThat(notices()).isEmpty();
    }

    @Test
    void engineFailureDoesNotReleaseOrNotify() {
        when(challengeClientPort.openAttemptCount(any(), any(), any())).thenThrow(new IllegalStateException("offline"));
        assertThat(releases.isReleased(cohort, challenge)).isFalse();
        assertThat(notices()).isEmpty();
    }

    @Test
    void archiveReleasesWithoutWindowOrAttemptChecksAndRetriesDoNotNotifyAgain() throws Exception {
        window(Instant.now().plusSeconds(3600));
        communities.archive(cohort, Instant.now(), TestOrganizations.ORGANIZATION_ID);
        communities.archive(cohort, Instant.now(), TestOrganizations.ORGANIZATION_ID);
        assertTwoNotices("/courses/" + cohort + "/community/posts/" + post);
    }

    @Test
    void anExistingGlobalReleaseIsNotAnnouncedAgainOnReadOrArchive() {
        jdbc.update("INSERT INTO challenge_releases (cohort_id, challenge_id, released_at) VALUES (?, ?, now())", cohort, challenge);
        assertThat(releases.isReleased(cohort, challenge)).isTrue();
        communities.archive(cohort, Instant.now(), TestOrganizations.ORGANIZATION_ID);
        assertThat(notices()).isEmpty();
    }

    @Test
    void aCohortArchivedBeforeTheNoticesDoesNotAnnounceOnAnotherArchiveEvent() {
        jdbc.update("UPDATE cohort_communities SET status = 'READ_ONLY', archived_at = now() - interval '30 days' "
                + "WHERE cohort_id = ?", cohort);
        communities.archive(cohort, Instant.now(), TestOrganizations.ORGANIZATION_ID);
        assertThat(recorder.reconcile()).isZero();
        assertThat(notices()).isEmpty();
    }

    @Test
    void aReadOnlyCommunityWithoutArchivedAtDoesNotAnnounceOnAnArchiveEvent() {
        jdbc.update("UPDATE cohort_communities SET status = 'READ_ONLY', archived_at = NULL, "
                + "resolution_notifications_since = NULL WHERE cohort_id = ?", cohort);
        communities.archive(cohort, Instant.now(), TestOrganizations.ORGANIZATION_ID);
        assertThat(recorder.reconcile()).isZero();
        assertThat(notices()).isEmpty();
        assertThat(jdbc.queryForObject("SELECT archived_at IS NOT NULL FROM cohort_communities WHERE cohort_id = ?",
                Boolean.class, cohort)).isTrue();
        assertThat(jdbc.queryForObject("SELECT resolution_notifications_since IS NULL FROM cohort_communities "
                + "WHERE cohort_id = ?", Boolean.class, cohort)).isTrue();
    }

    @Test
    void archivingFromTheAdminEndpointNeitherReleasesNorAnnounces() {
        window(Instant.now().plusSeconds(3600));
        var admin = GatewayPrincipal.person(UUID.randomUUID(), TestOrganizations.ORGANIZATION_ID, Set.of("ADMIN"));
        adminCommunities.updateStatus(cohort, new AdminUpdateCommunityStatusRequest("READ_ONLY", "Fin de cursada"), admin);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM challenge_releases WHERE cohort_id = ?",
                Integer.class, cohort)).isZero();
        assertThat(jdbc.queryForObject("SELECT resolution_notifications_since IS NULL FROM cohort_communities "
                + "WHERE cohort_id = ?", Boolean.class, cohort)).isTrue();
        assertThat(recorder.reconcile()).isZero();
        assertThat(notices()).isEmpty();
        assertThat(releases.isReleased(cohort, challenge)).isFalse();
    }

    @Test
    void aCourseArchiveAfterAnAdminArchiveReleasesAndAnnouncesOnce() throws Exception {
        window(Instant.now().plusSeconds(3600));
        var admin = GatewayPrincipal.person(UUID.randomUUID(), TestOrganizations.ORGANIZATION_ID, Set.of("ADMIN"));
        adminCommunities.updateStatus(cohort, new AdminUpdateCommunityStatusRequest("READ_ONLY", "Fin de cursada"), admin);
        communities.archive(cohort, Instant.now(), TestOrganizations.ORGANIZATION_ID);
        communities.archive(cohort, Instant.now(), TestOrganizations.ORGANIZATION_ID);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM challenge_releases WHERE cohort_id = ? AND challenge_id = ?",
                Integer.class, cohort, challenge)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT resolution_notifications_since IS NOT NULL FROM cohort_communities "
                + "WHERE cohort_id = ?", Boolean.class, cohort)).isTrue();
        assertThat(jdbc.queryForObject("SELECT archived_by_admin FROM cohort_communities WHERE cohort_id = ?",
                Boolean.class, cohort)).isFalse();
        assertThat(recorder.reconcile()).isZero();
        assertTwoNotices("/courses/" + cohort + "/community/posts/" + post);
        assertThat(releases.isReleased(cohort, challenge)).isTrue();
    }

    @Test
    void hiddenResolutionsUseTheCommunityDestination() throws Exception {
        jdbc.update("UPDATE posts SET status = 'HIDDEN' WHERE id = ?", post);
        assertThat(releases.isReleased(cohort, challenge)).isTrue();
        assertTwoNotices("/courses/" + cohort + "/community");
    }

    @Test
    void failedOutboxRollsBackReleaseAndCanRetry() throws Exception {
        jdbc.execute("ALTER TABLE outbox_events ADD CONSTRAINT reject_release_notice CHECK (event_type <> '" + TYPE + "')");
        try {
            assertThat(releases.isReleased(cohort, challenge)).isFalse();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM challenge_releases WHERE cohort_id = ? AND challenge_id = ?",
                    Integer.class, cohort, challenge)).isZero();
            assertThat(notices()).isEmpty();
        } finally {
            jdbc.execute("ALTER TABLE outbox_events DROP CONSTRAINT reject_release_notice");
        }
        assertThat(releases.isReleased(cohort, challenge)).isTrue();
        assertTwoNotices("/courses/" + cohort + "/community/posts/" + post);
    }

    @Test
    void completionArrivingAfterGlobalReleaseGetsOneNoticeOnReconciliation() {
        assertThat(releases.isReleased(cohort, challenge)).isTrue();
        UUID late = UUID.randomUUID();
        completed(late, TestOrganizations.ORGANIZATION_ID, challenge);
        releases.invalidate(cohort, challenge);
        assertThat(releases.isReleased(cohort, challenge)).isTrue();
        assertThat(notices()).hasSize(2);
        assertThat(recorder.reconcile()).isEqualTo(1);
        assertThat(recorder.reconcile()).isZero();
        assertThat(notices()).hasSize(3);
        assertThat(notices().stream().filter(raw -> raw.contains(late.toString())).count()).isEqualTo(1);
    }

    @Test
    void reconciliationRecoversLateCompletionsWithoutAReadAndDoesNotRepeatAfterOutboxCleanup() {
        assertThat(releases.isReleased(cohort, challenge)).isTrue();
        UUID late = UUID.randomUUID();
        completed(late, TestOrganizations.ORGANIZATION_ID, challenge);
        assertThat(recorder.reconcile()).isPositive();
        assertThat(notices()).hasSize(3);
        jdbc.update("DELETE FROM outbox_events WHERE event_type = ?", TYPE);
        recorder.reconcile();
        assertThat(notices()).isEmpty();
    }

    @Test
    void reconciliationDiscoversAChallengeWhoseFirstCompletionArrivesAfterArchive() {
        jdbc.update("DELETE FROM challenge_closures WHERE cohort_id = ?", cohort);
        communities.archive(cohort, Instant.now(), TestOrganizations.ORGANIZATION_ID);
        assertThat(notices()).isEmpty();
        completed(first, TestOrganizations.ORGANIZATION_ID, challenge);
        recorder.reconcile();
        recorder.reconcile();
        assertThat(notices()).hasSize(1);
    }

    @Test
    void aLateNoticeFailureDoesNotRevokeAnExistingReleaseAndCanRetry() {
        assertThat(releases.isReleased(cohort, challenge)).isTrue();
        completed(UUID.randomUUID(), TestOrganizations.ORGANIZATION_ID, challenge);
        jdbc.execute("ALTER TABLE outbox_events ADD CONSTRAINT reject_late_notice CHECK (event_type <> '" + TYPE + "') NOT VALID");
        try {
            assertThatThrownBy(() -> recorder.reconcile())
                    .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
            releases.invalidate(cohort, challenge);
            assertThat(releases.isReleased(cohort, challenge)).isTrue();
            assertThat(notices()).hasSize(2);
        } finally {
            jdbc.execute("ALTER TABLE outbox_events DROP CONSTRAINT reject_late_notice");
        }
        recorder.reconcile();
        assertThat(notices()).hasSize(3);
    }

    @Test
    void failedArchiveOutboxRollsBackTheArchiveAndRelease() throws Exception {
        jdbc.execute("ALTER TABLE outbox_events ADD CONSTRAINT reject_archive_notice CHECK (event_type <> '" + TYPE + "')");
        try {
            assertThatThrownBy(() -> communities.archive(cohort, Instant.now(), TestOrganizations.ORGANIZATION_ID))
                    .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
            assertThat(jdbc.queryForObject("SELECT status FROM cohort_communities WHERE cohort_id = ?", String.class, cohort))
                    .isEqualTo("ACTIVE");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM challenge_releases WHERE cohort_id = ?",
                    Integer.class, cohort)).isZero();
            assertThat(notices()).isEmpty();
        } finally {
            jdbc.execute("ALTER TABLE outbox_events DROP CONSTRAINT reject_archive_notice");
        }
        communities.archive(cohort, Instant.now(), TestOrganizations.ORGANIZATION_ID);
        assertTwoNotices("/courses/" + cohort + "/community/posts/" + post);
    }

    @Test
    void concurrentArchiveAndNormalReleaseNotifyEachStudentOnce() throws Exception {
        var start = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var normal = pool.submit(() -> { start.await(); return releases.isReleased(cohort, challenge); });
            var archive = pool.submit(() -> {
                start.await();
                return communities.archive(cohort, Instant.now(), TestOrganizations.ORGANIZATION_ID);
            });
            assertThat(normal.get(20, TimeUnit.SECONDS)).isTrue();
            assertThat(archive.get(20, TimeUnit.SECONDS).isReadOnly()).isTrue();
        }
        assertTwoNotices("/courses/" + cohort + "/community/posts/" + post);
    }
}
