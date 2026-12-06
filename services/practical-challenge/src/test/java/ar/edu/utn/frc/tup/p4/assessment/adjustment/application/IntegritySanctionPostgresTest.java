package ar.edu.utn.frc.tup.p4.assessment.adjustment.application;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService.AdjustCommand;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustment;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentOrigin;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure.AttemptGradeAdjustmentRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;
import ar.edu.utn.frc.tup.p4.engine.motor.PublishedGradeStore;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The integrity sanction on a migrated PostgreSQL: V207 admits the INTEGRITY origin, the capture-disabled
 * events are read by reason, and the job appends the 0.00 revision once.
 */
@SpringJUnitConfig(IntegritySanctionPostgresTest.Config.class)
@Testcontainers(disabledWithoutDocker = true)
class IntegritySanctionPostgresTest {

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(IntegritySanctionPostgresTest.class);

    private static final UUID ORGANIZATION = UUID.fromString("7e570000-0000-4000-8000-000000000001");
    private static final UUID OTHER_ORGANIZATION = UUID.fromString("7e570000-0000-4000-8000-000000000002");
    private static final UUID CORRECTION = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final String NO_FINAL_CORRECTION = "99999999-9999-9999-9999-999999999999";
    private static final String GENESIS_HASH = "0".repeat(64);
    private static final Instant EVENT_AT = Instant.parse("2026-11-14T10:00:00Z");
    private static final String COMPONENT = "ide-capture-extension";

    @Autowired
    private IntegritySanctionJob job;
    @Autowired
    private IntegritySanctionService sanctions;
    @Autowired
    private AttemptGradeAdjustmentService service;
    @Autowired
    private AttemptGradeAdjustmentRepository repository;
    @Autowired
    private AssessmentEventReadRepository events;
    @Autowired
    private EventPublisher publisher;
    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void readsOnlyTheFirmReasonsOfTheCaptureExtension() {
        String attempt = attempt("AUTOMATIC", ORGANIZATION, true);
        UUID session = session(attempt);
        event(session, 1, COMPONENT, "extension-disabled");
        event(session, 2, COMPONENT, "heartbeat-lost");
        event(session, 3, COMPONENT, "heartbeat-lost-while-editing");
        event(session, 4, "agent-watcher", "extension-disabled");

        assertThat(events.findCaptureDisabledEvents(attempt)).extracting(
                AssessmentEventReadRepository.CaptureDisabledEvent::reason)
                .containsExactly("extension-disabled", "heartbeat-lost-while-editing");
    }

    @Test
    void filesChangingWhileTheCaptureIsSilentNeverFailTheAttempt() {
        String attempt = attempt("AUTOMATIC", ORGANIZATION, true);
        event(session(attempt), 1, COMPONENT, "heartbeat-lost-while-editing");

        assertThat(candidates()).doesNotContain(attempt);
        job.run();
        assertThat(repository.hasIntegrityRevision(attempt)).isFalse();
    }

    @Test
    void onlyASessionThatAcceptedConsentSevenGetsTheAutomaticZero() {
        String underSix = attempt("AUTOMATIC", ORGANIZATION, true);
        String underSeven = attempt("AUTOMATIC", ORGANIZATION, true);
        event(session(underSix, "6"), 1, COMPONENT, "extension-disabled");
        event(session(underSeven, "7"), 1, COMPONENT, "extension-disabled");

        job.run();

        assertThat(repository.hasIntegrityRevision(underSix)).isFalse();
        assertThat(repository.hasIntegrityRevision(underSeven)).isTrue();
        assertThat(events.findCaptureDisabledEvents(underSix)).extracting(
                AssessmentEventReadRepository.CaptureDisabledEvent::reason).containsExactly("extension-disabled");
    }

    @Test
    void aHeartbeatLostAloneIsNeverACandidate() {
        String attempt = attempt("AUTOMATIC", ORGANIZATION, true);
        event(session(attempt), 1, COMPONENT, "heartbeat-lost");

        assertThat(candidates()).doesNotContain(attempt);
        job.run();
        assertThat(repository.hasIntegrityRevision(attempt)).isFalse();
    }

    @Test
    void sanctionsWithAZeroRevisionOnceAndNotifiesTheMotorOnce() {
        String attempt = attempt("AUTOMATIC", ORGANIZATION, true);
        event(session(attempt), 1, COMPONENT, "extension-disabled");

        job.run();
        job.run();

        List<GradeAdjustment> history = service.view(attempt).adjustments();
        assertThat(history).hasSize(1);
        GradeAdjustment sanction = history.getFirst();
        assertThat(sanction.origin()).isEqualTo(GradeAdjustmentOrigin.INTEGRITY);
        assertThat(sanction.quality()).isEqualByComparingTo("0.00");
        assertThat(sanction.previousQuality()).isEqualByComparingTo("70.00");
        assertThat(sanction.performedBy()).isEqualTo(IntegritySanctionService.SYSTEM_ACTOR);
        assertThat(sanction.reason()).isEqualTo("Capture extension disabled (extension-disabled) at " + EVENT_AT);
        verify(publisher, times(1)).publishGradeRectified(org.mockito.ArgumentMatchers.argThat(
                payload -> attempt.equals(payload.attemptId())));
    }

    @Test
    void doesNotReapplyTheSanctionAfterAProfessorRevertedIt() {
        String attempt = attempt("AUTOMATIC", ORGANIZATION, true);
        event(session(attempt), 1, COMPONENT, "extension-disabled");
        job.run();
        service.adjust(attempt, "professor-1", new AdjustCommand(new BigDecimal("70.00"), "Reverted.", null, false));

        job.run();

        assertThat(service.view(attempt).adjustments()).hasSize(2);
        assertThat(service.view(attempt).currentQuality()).isEqualByComparingTo("70.00");
        assertThat(candidates()).doesNotContain(attempt);
    }

    @Test
    void leavesOnlyTheSignalOnAttemptsTheMotorGradesByHand() {
        String manual = attempt("MANUAL", ORGANIZATION, true);
        String mixed = attempt("MIXED", ORGANIZATION, true);
        event(session(manual), 1, COMPONENT, "extension-disabled");
        event(session(mixed), 1, COMPONENT, "extension-disabled");

        job.run();

        assertThat(repository.hasIntegrityRevision(manual)).isFalse();
        assertThat(repository.hasIntegrityRevision(mixed)).isFalse();
        assertThat(service.view(manual).adjustments()).isEmpty();
        assertThat(service.view(mixed).adjustments()).isEmpty();
    }

    @Test
    void doesNothingWithoutAFinalCorrection() {
        String attempt = attempt("AUTOMATIC", ORGANIZATION, false);
        event(session(attempt), 1, COMPONENT, "extension-disabled");

        job.run();

        assertThat(repository.hasIntegrityRevision(attempt)).isFalse();
        assertThat(sanctions.sanction(new AttemptGradeAdjustmentRepository.SanctionCandidate(attempt, ORGANIZATION,
                "extension-disabled", EVENT_AT))).isEmpty();
    }

    @Test
    void everyCandidateCarriesTheOrganizationOfItsOwnAttempt() {
        String mine = attempt("AUTOMATIC", ORGANIZATION, true);
        String theirs = attempt("AUTOMATIC", OTHER_ORGANIZATION, true);
        String clean = attempt("AUTOMATIC", OTHER_ORGANIZATION, true);
        event(session(mine), 1, COMPONENT, "extension-disabled");
        event(session(theirs), 1, COMPONENT, "extension-disabled");

        var found = repository.findSanctionCandidates(1000);

        assertThat(found).filteredOn(candidate -> candidate.attemptId().equals(mine))
                .extracting(candidate -> candidate.organizationId()).containsExactly(ORGANIZATION);
        assertThat(found).filteredOn(candidate -> candidate.attemptId().equals(theirs))
                .extracting(candidate -> candidate.organizationId()).containsExactly(OTHER_ORGANIZATION);
        job.run();
        assertThat(repository.hasIntegrityRevision(clean)).isFalse();
        assertThat(repository.hasIntegrityRevision(mine)).isTrue();
        assertThat(repository.hasIntegrityRevision(theirs)).isTrue();
    }

    @Test
    void v207AdmitsTheIntegrityOriginWithoutARecalculation() {
        String attempt = attempt("AUTOMATIC", ORGANIZATION, true);
        event(session(attempt), 1, COMPONENT, "extension-disabled");
        job.run();

        assertThat(jdbc.queryForObject("SELECT origin FROM attempt_grade_adjustments WHERE attempt_id = ?",
                String.class, attempt)).isEqualTo("INTEGRITY");
        assertThat(jdbc.queryForObject("SELECT recalculation_id IS NULL FROM attempt_grade_adjustments"
                + " WHERE attempt_id = ?", Boolean.class, attempt)).isTrue();
    }

    private List<String> candidates() {
        return repository.findSanctionCandidates(1000).stream().map(candidate -> candidate.attemptId()).toList();
    }

    private String attempt(String mode, UUID organization, boolean announced) {
        String language = UUID.randomUUID().toString();
        String profile = UUID.randomUUID().toString();
        String type = UUID.randomUUID().toString();
        String challenge = UUID.randomUUID().toString();
        String attempt = announced ? UUID.randomUUID().toString() : NO_FINAL_CORRECTION;
        jdbc.update("INSERT INTO languages (language_id,name) VALUES (?, ?)", language, language.substring(0, 20));
        jdbc.update("INSERT INTO profiles (profile_id,name,language_id,version,is_active) VALUES (?, 'test', ?, 1, true)",
                profile, language);
        jdbc.update("INSERT INTO challenge_types (challenge_type_id,profile_id,modification_datetime,version,"
                + "is_active,allow_multifile) VALUES (?, ?, now(), 1, true, false)", type, profile);
        jdbc.update("INSERT INTO practical_challenges (practical_challenge_id,challenge_type_id,statement,"
                + "repository_url,version_commit_sha,creation_datetime,version,organization_id) "
                + "VALUES (?, ?, 'test', 'https://example.invalid', 'sha', now(), 1, ?)", challenge, type,
                organization);
        jdbc.update("INSERT INTO attempts (attempt_id, practical_challenge_id, repository_url, creation_datetime, "
                + "grading_mode, organization_id) VALUES (?, ?, 'https://example.invalid/attempt', now(), ?, ?)",
                attempt, challenge, mode, organization);
        if (announced) {
            new PublishedGradeStore(jdbc).recordFirst(attempt, EngineCorrectionStatus.COMPLETED,
                    new BigDecimal("70.00"), CORRECTION, null);
        }
        return attempt;
    }

    private UUID session(String attemptId) {
        return session(attemptId, "7");
    }

    private UUID session(String attemptId, String consentVersion) {
        UUID sessionId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO assessment_sessions (
                    session_id, attempt_id, student_id, device_key_id, device_public_key, install_id,
                    app_version, os, token_expires_at, scopes, state, liveness,
                    created_at, version, last_client_seq, last_client_hash, last_server_hash)
                VALUES (?, ?, ?, ?, ?, ?, '1.0', 'test', ?, 'INGEST', 'ACTIVE', 'ONLINE',
                    now(), 0, 0, ?, ?)
                """, sessionId, attemptId, "student-" + sessionId, "key-" + sessionId,
                "F23uIo1343BJobdLoxZnqqO0TMrJOiF1lpNjQCf4zqk=", UUID.randomUUID(),
                Timestamp.from(Instant.parse("2027-10-05T10:00:00Z")), GENESIS_HASH, GENESIS_HASH);
        jdbc.update("""
                INSERT INTO assessment_consents (consent_id, session_id, attempt_id, student_id, consent_version,
                    accepted_at, text_hash, recorded_at)
                VALUES (?, ?, ?, ?, ?, now(), ?, now())
                """, UUID.randomUUID(), sessionId, attemptId, "student-" + sessionId, consentVersion, GENESIS_HASH);
        return sessionId;
    }

    private void event(UUID sessionId, long seq, String component, String reason) {
        String payload = "{\"component\":\"" + component + "\",\"reason\":\"" + reason + "\"}";
        String hash = String.format("%064x", seq);
        jdbc.update("""
                INSERT INTO assessment_events (event_id, session_id, stream, seq, client_ts, server_ts,
                    event_type, type_version, payload, payload_canonical, payload_hash, prev_hash,
                    event_hash, source, confidence)
                VALUES (?, ?, 'CLIENT', ?, ?, ?, 'CAPTURE_INTERRUPTED', 1, ?::jsonb, ?, ?, ?, ?, 'AGENT',
                    'CLIENT_REPORTED')
                """, UUID.randomUUID(), sessionId, seq, Timestamp.from(EVENT_AT.minusSeconds(1)),
                Timestamp.from(EVENT_AT.plusSeconds(seq - 1)), payload, payload, hash, GENESIS_HASH, hash);
    }

    /** Spring wiring on a migrated PostgreSQL; the base correction is a stub of JPA. */
    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement
    static class Config {

        @Bean
        DataSource dataSource() {
            DriverManagerDataSource source = new DriverManagerDataSource(
                    POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
            Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
            return source;
        }

        @Bean
        JdbcTemplate jdbcTemplate(DataSource source) {
            return new JdbcTemplate(source);
        }

        @Bean
        DataSourceTransactionManager transactionManager(DataSource source) {
            return new DataSourceTransactionManager(source);
        }

        @Bean
        AttemptGradeAdjustmentRepository adjustmentRepository(JdbcTemplate template) {
            return new AttemptGradeAdjustmentRepository(template);
        }

        @Bean
        AssessmentEventReadRepository eventReadRepository(JdbcTemplate template) {
            return new AssessmentEventReadRepository(template);
        }

        @Bean
        EventPublisher eventPublisher() {
            return mock(EventPublisher.class);
        }

        @Bean
        EngineCorrectionJpaRepository correctionRepository() {
            EngineCorrectionJpaRepository corrections = mock(EngineCorrectionJpaRepository.class);
            EngineCorrectionEntity base = EngineCorrectionEntity.builder().id(CORRECTION)
                    .quality(new BigDecimal("70.00")).status(EngineCorrectionStatus.COMPLETED).build();
            when(corrections.findFirstByAttemptIdAndStatusNotOrderByCreationDatetimeDesc(anyString(),
                    eq(EngineCorrectionStatus.PARTIAL))).thenReturn(Optional.of(base));
            when(corrections.findFirstByAttemptIdAndStatusNotOrderByCreationDatetimeDesc(NO_FINAL_CORRECTION,
                    EngineCorrectionStatus.PARTIAL)).thenReturn(Optional.empty());
            return corrections;
        }

        @Bean
        AttemptGradeAdjustmentService service(AttemptGradeAdjustmentRepository repository,
                EngineCorrectionJpaRepository corrections, EventPublisher publisher) {
            return new AttemptGradeAdjustmentService(repository, corrections, Clock.systemUTC(), publisher);
        }

        @Bean
        IntegritySanctionService sanctionService(AttemptGradeAdjustmentService service,
                AttemptGradeAdjustmentRepository repository) {
            return new IntegritySanctionService(service, repository);
        }

        @Bean
        IntegritySanctionJob sanctionJob(AttemptGradeAdjustmentRepository repository,
                IntegritySanctionService sanctions) {
            return new IntegritySanctionJob(repository, sanctions, 1000);
        }
    }
}
