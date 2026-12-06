package ar.edu.utn.frc.tup.p4.assessment.git.infrastructure;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import ar.edu.utn.frc.tup.p4.assessment.git.domain.RefUpdate;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.RefUpdateKind;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitPushComparisonPort;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitPushDelta;
import ar.edu.utn.frc.tup.p4.assessment.session.application.PairingCodeService;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.ConsentCatalog;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeTypeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LanguageJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.support.DeviceKeyFixture;
import ar.edu.utn.frc.tup.p4.support.SessionTestClient;
import ar.edu.utn.frc.tup.p4.workspace.application.port.StudentIdentityProvider;
import ar.edu.utn.frc.tup.p4.workspace.domain.StudentIdentity;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.flywaydb.core.Flyway;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

/** V22 journal receipt is committed to real PostgreSQL before the adapter acknowledges it. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "app.assessment.mock.enabled=true",
        "app.assessment.pairing-pepper-ref=inline:outbox-test-pepper",
        "app.assessment.max-codes-per-attempt=50",
        "app.assessment.session.rate-limit.max-requests=1000"})
@AutoConfigureMockMvc
class JdbcGitEvidenceOutboxPostgresTest {

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(JdbcGitEvidenceOutboxPostgresTest.class);

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", POSTGRES::getDriverClassName);
        registry.add("spring.flyway.enabled", () -> true);
    }

    @TestConfiguration
    static class VerifiedTestIdentity {

        @Bean
        @Primary
        StudentIdentityProvider testStudentIdentityProvider() {
            return studentId -> StudentIdentity.of("12345678", studentId, "student@example.edu", "42");
        }
    }

    @Autowired private JdbcGitEvidenceOutboxAdapter outbox;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private MockMvc mockMvc;
    @Autowired private PairingCodeService pairingCodes;
    @Autowired private ConsentCatalog consentCatalog;
    @Autowired private LanguageJpaRepository languages;
    @Autowired private ProfileJpaRepository profiles;
    @Autowired private ChallengeTypeJpaRepository challengeTypes;
    @Autowired private PracticalChallengeJpaRepository challenges;
    @Autowired private AttemptJpaRepository attempts;
    @MockitoBean private GitPushComparisonPort comparisons;

    private UUID sessionId;
    private AttemptEntity attempt;

    @BeforeEach
    void openSession() throws Exception {
        jdbc.update("delete from git_evidence_outbox");
        AttemptFixture fixture = new AttemptFixture(languages, profiles, challengeTypes, challenges, attempts);
        attempt = fixture.createAttempt("student-1");
        SessionTestClient client = new SessionTestClient(mockMvc, pairingCodes, consentCatalog, Instant::now);
        SessionTestClient.Paired paired = client.pair(attempt, UUID.randomUUID().toString(), new DeviceKeyFixture());
        sessionId = UUID.fromString(paired.sessionId());
    }

    @Test
    void durableFetchAndPushReceiptsAreStoredWithObservedFacts() {
        assertThat(outbox.isDurable()).isTrue();
        String oldSha = "1111111111111111111111111111111111111111";
        String newSha = "2222222222222222222222222222222222222222";
        when(comparisons.compare("org/attempt", attempt.getCourseCohortId(), oldSha, newSha))
                .thenReturn(new GitPushDelta(2, List.of("src/App.java"),
                        List.of(new GitPushDelta.FileDelta("src/App.java", 10, 4)), 10, 4, true));
        when(comparisons.readMainHead("org/attempt", attempt.getCourseCohortId()))
                .thenReturn(java.util.Optional.of(newSha));

        outbox.recordFetch(sessionId);
        outbox.recordPushAccepted(sessionId,
                List.of(new RefUpdate("refs/heads/main", oldSha, newSha, RefUpdateKind.UPDATE)), "SUBMIT", 123L);

        assertThat(jdbc.queryForObject("select count(*) from git_evidence_outbox", Long.class)).isEqualTo(2L);
        assertThat(jdbc.queryForObject("select payload ->> 'event_type' from git_evidence_outbox "
                + "where payload ->> 'event_type' = 'GIT_FETCH'", String.class)).isEqualTo("GIT_FETCH");
        assertThat(jdbc.queryForObject("select payload -> 'updates' -> 0 ->> 'new_sha' from git_evidence_outbox "
                + "where payload ->> 'event_type' = 'GIT_PUSH_ACCEPTED'", String.class)).isEqualTo(newSha);
        outbox.recoverPending();

        assertThat(jdbc.queryForObject("select delivery_state from git_evidence_outbox "
                + "where payload ->> 'event_type' = 'GIT_PUSH_ACCEPTED'", String.class)).isEqualTo("DELIVERED");
        Map<String, Object> event = jdbc.queryForMap("""
                select stream, source, confidence,
                       payload -> 'changedFiles' ->> 0 as changed_file,
                       payload -> 'fileDeltas' -> 0 ->> 'path' as delta_file,
                       payload ->> 'addedLines' as added_lines,
                       payload ->> 'removedLines' as removed_lines,
                       payload ->> 'diffComplete' as diff_complete
                from assessment_events
                where session_id = ? and event_type = 'GIT_PUSH_ACCEPTED'
                """, sessionId);
        assertThat(event).containsEntry("stream", "SERVER")
                .containsEntry("source", "GIT_PROXY")
                .containsEntry("confidence", "ATTESTED")
                .containsEntry("changed_file", "src/App.java")
                .containsEntry("delta_file", "src/App.java")
                .containsEntry("added_lines", "10")
                .containsEntry("removed_lines", "4")
                .containsEntry("diff_complete", "true");
        assertThat(attempts.findById(attempt.getId()).orElseThrow().getHeadSha()).isEqualTo(newSha);
    }

    @Test
    void retriesComparisonAndHeadReconciliationBeforeDeliveringTheReceipt() {
        String oldSha = "3333333333333333333333333333333333333333";
        String newSha = "4444444444444444444444444444444444444444";
        GitPushDelta delta = new GitPushDelta(1, List.of("src/App.java"),
                List.of(new GitPushDelta.FileDelta("src/App.java", 1, 0)), 1, 0, true);
        when(comparisons.compare("org/attempt", attempt.getCourseCohortId(), oldSha, newSha))
                .thenThrow(new IllegalStateException("provider unavailable"))
                .thenReturn(delta);
        when(comparisons.readMainHead("org/attempt", attempt.getCourseCohortId()))
                .thenReturn(java.util.Optional.of(newSha));
        outbox.recordPushAccepted(sessionId,
                List.of(new RefUpdate("refs/heads/main", oldSha, newSha, RefUpdateKind.UPDATE)), null, 10L);

        outbox.recoverPending();
        assertThat(jdbc.queryForObject("select delivery_state from git_evidence_outbox", String.class))
                .isEqualTo("PENDING");

        outbox.recoverPending();
        assertThat(jdbc.queryForObject("select delivery_state from git_evidence_outbox", String.class))
                .isEqualTo("DELIVERED");
        assertThat(attempts.findById(attempt.getId()).orElseThrow().getHeadSha()).isEqualTo(newSha);
    }

    @Test
    void deliversTheReceiptWithoutProviderConfirmationWhenTheProviderCannotConfirmHeads() {
        when(comparisons.skipsProviderConfirmation()).thenReturn(true);
        when(comparisons.compare(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString()))
                .thenReturn(GitPushDelta.unavailable());
        outbox.recordPushAccepted(sessionId, List.of(new RefUpdate("refs/heads/main",
                "1111111111111111111111111111111111111111", "2222222222222222222222222222222222222222",
                RefUpdateKind.UPDATE)), null, 0L);

        outbox.recoverPending();

        assertThat(jdbc.queryForObject("select delivery_state from git_evidence_outbox "
                + "where payload ->> 'event_type' = 'GIT_PUSH_ACCEPTED'", String.class)).isEqualTo("DELIVERED");
        assertThat(outbox.isDurable(sessionId)).isTrue();
    }

    @Test
    void stalePendingReceiptStaysPendingForRetryAndKeepsProxyGateClosed() {
        String oldSha = "1111111111111111111111111111111111111111";
        String newSha = "2222222222222222222222222222222222222222";
        outbox.recordPushAccepted(sessionId,
                List.of(new RefUpdate("refs/heads/main", oldSha, newSha, RefUpdateKind.UPDATE)), null, 0L);
        jdbc.update("update git_evidence_outbox set accepted_at = now() - interval '2 minutes'");

        assertThat(outbox.isDurable(sessionId)).isFalse();
        assertThat(outbox.isDurable()).isTrue();
        assertThat(outbox.isDurable(UUID.randomUUID())).isTrue();
        outbox.recoverPending();

        assertThat(jdbc.queryForObject("select delivery_state from git_evidence_outbox "
                + "where payload ->> 'event_type' = 'GIT_PUSH_ACCEPTED'", String.class))
                .isEqualTo("PENDING");
        assertThat(outbox.isDurable(sessionId)).isFalse();
    }

    @Test
    void createReceiptProjectsImmediatelyWithoutWaitingForTheRecoveryThreshold() {
        when(comparisons.readMainHead("org/attempt", attempt.getCourseCohortId()))
                .thenReturn(java.util.Optional.of("2222222222222222222222222222222222222222"));
        outbox.recordPushAccepted(sessionId,
                List.of(new RefUpdate("refs/heads/main", "0000000000000000000000000000000000000000",
                        "2222222222222222222222222222222222222222",
                        RefUpdateKind.CREATE)), null, 0L);

        assertThat(outbox.isDurable(sessionId)).isTrue();
        outbox.recoverPending();

        assertThat(jdbc.queryForObject("select delivery_state from git_evidence_outbox "
                + "where payload ->> 'event_type' = 'GIT_PUSH_ACCEPTED'", String.class)).isEqualTo("DELIVERED");
        assertThat(outbox.isDurable()).isTrue();
    }

    @Test
    void pendingReceiptWhoseHeadWasWrittenIsDeliveredByRecovery() {
        String oldSha = "1111111111111111111111111111111111111111";
        String newSha = "2222222222222222222222222222222222222222";
        when(comparisons.compare("org/attempt", attempt.getCourseCohortId(), oldSha, newSha))
                .thenReturn(new GitPushDelta(1, List.of("src/App.java"),
                        List.of(new GitPushDelta.FileDelta("src/App.java", 1, 0)), 1, 0, true));
        when(comparisons.readMainHead("org/attempt", attempt.getCourseCohortId()))
                .thenReturn(java.util.Optional.of(newSha));
        outbox.recordPushAccepted(sessionId,
                List.of(new RefUpdate("refs/heads/main", oldSha, newSha, RefUpdateKind.UPDATE)), null, 0L);
        jdbc.update("update git_evidence_outbox set accepted_at = now() - interval '2 minutes'");
        jdbc.update("update attempts set head_sha = ? where attempt_id = ?", newSha, attempt.getId());

        outbox.recoverPending();

        assertThat(jdbc.queryForObject("select delivery_state from git_evidence_outbox "
                + "where payload ->> 'event_type' = 'GIT_PUSH_ACCEPTED'", String.class))
                .isEqualTo("DELIVERED");
    }

    @Test
    void retryRecoveryReadsAndMatchesProviderMainHeadBeforeProjecting() {
        String oldSha = "1111111111111111111111111111111111111111";
        String newSha = "2222222222222222222222222222222222222222";
        when(comparisons.readMainHead("org/attempt", attempt.getCourseCohortId()))
                .thenReturn(java.util.Optional.of(newSha));
        when(comparisons.compare("org/attempt", attempt.getCourseCohortId(), oldSha, newSha))
                .thenReturn(new GitPushDelta(1, List.of(), List.of(), 0, 0, true));
        outbox.recordPushAccepted(sessionId,
                List.of(new RefUpdate("refs/heads/main", oldSha, newSha, RefUpdateKind.UPDATE)), null, 0L);

        outbox.recoverPending();

        assertThat(attempts.findById(attempt.getId()).orElseThrow().getHeadSha()).isEqualTo(newSha);
        assertThat(jdbc.queryForObject("select delivery_state from git_evidence_outbox", String.class))
                .isEqualTo("DELIVERED");
    }

    @Test
    void unavailableOrMismatchedProviderMainHeadLeavesReceiptPendingAndAttemptHeadHonest() {
        String oldSha = "1111111111111111111111111111111111111111";
        String newSha = "2222222222222222222222222222222222222222";
        when(comparisons.readMainHead("org/attempt", attempt.getCourseCohortId()))
                .thenReturn(java.util.Optional.of("3333333333333333333333333333333333333333"));
        outbox.recordPushAccepted(sessionId,
                List.of(new RefUpdate("refs/heads/main", oldSha, newSha, RefUpdateKind.UPDATE)), null, 0L);

        outbox.recoverPending();

        assertThat(attempts.findById(attempt.getId()).orElseThrow().getHeadSha()).isNull();
        assertThat(jdbc.queryForObject("select delivery_state from git_evidence_outbox", String.class))
                .isEqualTo("PENDING");
    }

    @Test
    void providerNotFoundMainHeadLeavesReceiptPendingAndAttemptHeadHonest() {
        String oldSha = "1111111111111111111111111111111111111111";
        String newSha = "2222222222222222222222222222222222222222";
        when(comparisons.readMainHead("org/attempt", attempt.getCourseCohortId()))
                .thenThrow(new ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderNotFoundException("missing"));
        outbox.recordPushAccepted(sessionId,
                List.of(new RefUpdate("refs/heads/main", oldSha, newSha, RefUpdateKind.UPDATE)), null, 0L);

        outbox.recoverPending();

        assertThat(attempts.findById(attempt.getId()).orElseThrow().getHeadSha()).isNull();
        assertThat(jdbc.queryForObject("select delivery_state from git_evidence_outbox", String.class))
                .isEqualTo("PENDING");
    }

    @Test
    void postAcceptanceProjectionFailureKeepsTheDurableReceiptPendingUntilProviderConfirmsIt() {
        String oldSha = "1111111111111111111111111111111111111111";
        String newSha = "2222222222222222222222222222222222222222";
        when(comparisons.readMainHead("org/attempt", attempt.getCourseCohortId()))
                .thenReturn(java.util.Optional.empty(), java.util.Optional.of(newSha));
        when(comparisons.compare("org/attempt", attempt.getCourseCohortId(), oldSha, newSha))
                .thenReturn(new GitPushDelta(1, List.of(), List.of(), 0, 0, true));
        outbox.recordPushAccepted(sessionId,
                List.of(new RefUpdate("refs/heads/main", oldSha, newSha, RefUpdateKind.UPDATE)), null, 0L);

        outbox.recoverPending();
        assertThat(jdbc.queryForObject("select delivery_state from git_evidence_outbox", String.class))
                .isEqualTo("PENDING");
        assertThat(attempts.findById(attempt.getId()).orElseThrow().getHeadSha()).isNull();

        outbox.recoverPending();
        assertThat(jdbc.queryForObject("select delivery_state from git_evidence_outbox", String.class))
                .isEqualTo("DELIVERED");
        assertThat(attempts.findById(attempt.getId()).orElseThrow().getHeadSha()).isEqualTo(newSha);
    }

    @Test
    void rollsBackAnOutboxWriteWithoutAnOwningSession() {
        UUID unknown = UUID.randomUUID();
        assertThatThrownBy(() -> outbox.recordFetch(unknown)).isInstanceOf(RuntimeException.class);
        assertThat(jdbc.queryForObject("select count(*) from git_evidence_outbox", Long.class)).isZero();
    }

    @Test
    void flywayAppliesTheForwardOnlyLegacyDeadlineRepairMigration() {
        assertThat(jdbc.queryForObject("select count(*) from flyway_schema_history where version = '28'",
                Long.class)).isEqualTo(1L);
    }

    @Test
    void legacySessionsWithSentinelDeadlineAreRevokedAndCannotRemainActive() {
        String url = POSTGRES.getJdbcUrl();
        String username = POSTGRES.getUsername();
        String password = POSTGRES.getPassword();
        String schema = "legacy_deadline_upgrade";
        org.flywaydb.core.Flyway legacy = org.flywaydb.core.Flyway.configure()
                .dataSource(url, username, password).schemas(schema).defaultSchema(schema).createSchemas(true)
                .locations("classpath:db/migration").cleanDisabled(false).load();
        legacy.clean();
        org.flywaydb.core.Flyway.configure().dataSource(url, username, password)
                .schemas(schema).defaultSchema(schema).createSchemas(true)
                .locations("classpath:db/migration").target("27").load().migrate();
        String schemaUrl = url + (url.contains("?") ? "&" : "?") + "currentSchema=" + schema;
        org.springframework.jdbc.core.JdbcTemplate migrationJdbc = new org.springframework.jdbc.core.JdbcTemplate(
                new org.springframework.jdbc.datasource.DriverManagerDataSource(schemaUrl, username, password));
        migrationJdbc.update("INSERT INTO assessment_sessions (session_id, attempt_id, student_id, active_attempt_id, "
                + "state, liveness, device_key_id, device_public_key, install_id, app_version, os, "
                + "token_hash, token_expires_at, scopes, created_at, version, total_deadline_at) "
                + "VALUES (?, ?, 'legacy-student', ?, 'ACTIVE', 'ONLINE', ?, ?, ?, '1', 'test', ?, ?, 'GIT', "
                + "now(), 0, '9999-12-31T23:59:59Z')", UUID.randomUUID(), attempt.getId(), attempt.getId(),
                "a".repeat(64), "MCowBQYDK2VwAyE=" + "A".repeat(44), UUID.randomUUID(), "b".repeat(64),
                java.sql.Timestamp.from(Instant.now().plusSeconds(3600)));
        org.flywaydb.core.Flyway.configure().dataSource(url, username, password)
                .schemas(schema).defaultSchema(schema).createSchemas(true)
                .locations("classpath:db/migration").load().migrate();

        assertThat(migrationJdbc.queryForObject("select count(*) from assessment_sessions where state = 'EXPIRED' "
                + "and active_attempt_id is null and total_deadline_at >= '9999-12-31'", Long.class)).isEqualTo(1L);
    }

    @Test
    void legacySessionCannotRenewUsingTheFarFutureDeadlineSentinel() {
        ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionEntity legacy =
                ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionEntity.builder()
                        .id(UUID.randomUUID()).attemptId("legacy-attempt").studentId("legacy-student")
                        .state(ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionState.ACTIVE)
                        .liveness(ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionLiveness.ONLINE)
                        .deviceKeyId("a".repeat(64)).devicePublicKey("key").installId(UUID.randomUUID())
                        .appVersion("1").os("test")
                        .tokenExpiresAt(Instant.now().plusSeconds(600)).scopes("GIT").createdAt(Instant.now())
                        .totalDeadlineAt(Instant.parse("9999-12-31T23:59:59Z")).build();
        assertThatThrownBy(() -> legacy.capToTotalDeadline(Instant.now().plusSeconds(600),
                java.time.Duration.ofMinutes(10))).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void forwardMigrationAddsStudentLegajoForCurrentAttempts() {
        assertThat(jdbc.queryForObject("select count(*) from flyway_schema_history where version = '29'",
                Long.class)).isEqualTo(1L);
        assertThat(jdbc.queryForObject("select student_legajo from attempts where attempt_id = ?",
                String.class, attempt.getId())).isEqualTo("12345678");
    }
}
