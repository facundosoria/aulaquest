package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.application.DeadlineFreezeService.Outcome;
import ar.edu.utn.frc.tup.p4.assessment.session.application.DeadlineUploadClaimService.DeadlineUploadClaim;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionLiveness;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionScope;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionState;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AttemptNotActiveException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.DeadlineUploadRefusedException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.SessionStore;
import ar.edu.utn.frc.tup.p4.events.kafka.AttemptFinalizedPayload;
import ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeTypeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LanguageJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.support.MutableClock;
import ar.edu.utn.frc.tup.p4.workspace.application.AttemptBranchHeadResolver;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.EnumSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The deadline freeze of an attempt with an automatic Desktop submission, on H2 with the real freeze, repositories
 * and locking, a fixed clock and the provider and the evaluation dispatch mocked: what is frozen, when, and that the
 * manual submit cannot race it.
 */
@SpringBootTest(properties = {
        "app.assessment.enabled=true",
        "app.assessment.mock.enabled=true",
        "app.assessment.pairing-pepper-ref=inline:test-pepper",
        "app.assessment.deadline-upload.enabled=true"})
class DeadlineUploadFreezeIntegrationTest {

    private static final Instant DEADLINE = Instant.parse("2026-11-20T12:00:00Z");

    private static final String SEALED = "a".repeat(40);

    private static final String FALLBACK = "b".repeat(40);

    private static final String LATER = "c".repeat(40);

    @Autowired
    private DeadlineFreezeService freezes;

    @Autowired
    private DeadlineUploadClaimService uploads;

    @Autowired
    private AssessmentSubmitService submits;

    @Autowired
    private SessionStore sessions;

    @Autowired
    private MutableClock clock;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private AttemptJpaRepository attempts;

    @Autowired
    private LanguageJpaRepository languages;

    @Autowired
    private ProfileJpaRepository profiles;

    @Autowired
    private ChallengeTypeJpaRepository challengeTypes;

    @Autowired
    private PracticalChallengeJpaRepository challenges;

    @MockitoBean
    private AttemptBranchHeadResolver heads;

    @MockitoBean
    private WorkspaceService workspace;

    @MockitoBean
    private DeadlineEvaluationDispatcher dispatcher;

    @MockitoBean
    private EventPublisher publisher;

    private AttemptFixture fixture;

    @TestConfiguration
    static class FixedClockConfig {

        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock(DEADLINE);
        }
    }

    @BeforeEach
    void setUp() {
        clock.set(DEADLINE.plusSeconds(5));
        fixture = new AttemptFixture(languages, profiles, challengeTypes, challenges, attempts);
        clearInvocations(publisher, dispatcher);
        when(dispatcher.dispatch(any(), any(), any())).thenReturn(DeadlineEvaluationDispatcher.Outcome.ACKNOWLEDGED);
    }

    private String attempt(String policy) {
        String id = fixture.createAttempt("student-" + System.nanoTime()).getId();
        jdbc.update("UPDATE attempts SET deadline = ?, on_time_limit = ?, attempt_mode = 'PRACTICE' "
                + "WHERE attempt_id = ?", Timestamp.from(DEADLINE), policy, id);
        return id;
    }

    private UUID session(String attemptId, boolean optedIn) {
        UUID id = UUID.randomUUID();
        sessions.save(AssessmentSessionEntity.builder().id(id).attemptId(attemptId).studentId("student")
                .activeAttemptId(attemptId).state(SessionState.ACTIVE).liveness(SessionLiveness.ONLINE)
                .deviceKeyId("k".repeat(64)).devicePublicKey("key").installId(UUID.randomUUID())
                .appVersion("1.0.0").os("Linux").tokenExpiresAt(DEADLINE.plus(Duration.ofMinutes(10)))
                .scopes(AssessmentSessionEntity.joinScopes(EnumSet.allOf(SessionScope.class)))
                .createdAt(DEADLINE.minus(Duration.ofMinutes(5))).supportsDeadlineUpload(optedIn).build());
        return id;
    }

    private DeadlineUploadClaim claimWithFallback(String attemptId, UUID sessionId) {
        when(heads.resolveHead(attemptId)).thenReturn(Optional.of(FALLBACK));
        return uploads.claim(attemptId, sessionId, SEALED);
    }

    private Map<String, Object> row(String id) {
        return jdbc.queryForMap("SELECT submitted_sha, submission_datetime, freeze_mode, freeze_head_source "
                + "FROM attempts WHERE attempt_id = ?", id);
    }

    private static Instant instantOf(Object column) {
        return column instanceof Timestamp timestamp ? timestamp.toInstant() : ((OffsetDateTime) column).toInstant();
    }

    @Test
    void aConfirmedSealedCommitIsFrozenOnceAtTheOriginalDeadline() {
        String id = attempt("SUBMIT");
        UUID sessionId = session(id, true);
        DeadlineUploadClaim claim = claimWithFallback(id, sessionId);
        uploads.confirmAccepted(id, sessionId, claim.uploadId());
        clock.set(DEADLINE.plusSeconds(40));

        assertThat(freezes.freezeIfDue(id, clock.instant())).isEqualTo(Outcome.FROZEN);
        assertThat(freezes.freezeIfDue(id, clock.instant())).isEqualTo(Outcome.ALREADY_FROZEN);

        Map<String, Object> frozen = row(id);
        assertThat(frozen.get("submitted_sha")).isEqualTo(SEALED);
        assertThat(frozen.get("freeze_mode")).isEqualTo("AUTO_DEADLINE");
        assertThat(frozen.get("freeze_head_source")).isEqualTo("DEADLINE_UPLOAD");
        assertThat(instantOf(frozen.get("submission_datetime"))).isEqualTo(DEADLINE);
        verify(publisher, times(1)).publishAttemptFinalized(new AttemptFinalizedPayload(id, DEADLINE));
        verify(dispatcher, times(1)).dispatch(id, SEALED, DEADLINE);
    }

    @Test
    void aLostGitAnswerIsRecoveredFromTheExactProviderHead() {
        String id = attempt("SUBMIT");
        UUID sessionId = session(id, true);
        claimWithFallback(id, sessionId);
        when(heads.resolveHead(id)).thenReturn(Optional.of(SEALED));

        assertThat(freezes.freezeIfDue(id, DEADLINE.plusSeconds(20))).isEqualTo(Outcome.FROZEN);

        assertThat(row(id).get("submitted_sha")).isEqualTo(SEALED);
        assertThat(row(id).get("freeze_head_source")).isEqualTo("DEADLINE_UPLOAD");
    }

    @Test
    void aPendingClaimWaitsInsideItsWindowAndThenFreezesTheRecordedFallback() {
        String id = attempt("SUBMIT");
        UUID sessionId = session(id, true);
        DeadlineUploadClaim claim = claimWithFallback(id, sessionId);
        // A ref read after the deadline that is not the sealed commit is never delivered.
        when(heads.resolveHead(id)).thenReturn(Optional.of(LATER));

        assertThat(freezes.freezeIfDue(id, DEADLINE.plusSeconds(60))).isEqualTo(Outcome.NOT_DUE);
        assertThat(row(id).get("submission_datetime")).isNull();

        assertThat(freezes.freezeIfDue(id, claim.uploadUntil())).isEqualTo(Outcome.FROZEN);
        assertThat(row(id).get("submitted_sha")).isEqualTo(FALLBACK);
        assertThat(row(id).get("freeze_head_source")).isEqualTo("DEADLINE_FALLBACK");
        assertThat(instantOf(row(id).get("submission_datetime"))).isEqualTo(DEADLINE);
        verify(dispatcher, times(1)).dispatch(id, FALLBACK, DEADLINE);
    }

    @Test
    void pastTheBoundOnlyTheDurableConfirmationCountsNotAProviderRead() {
        String id = attempt("SUBMIT");
        UUID sessionId = session(id, true);
        DeadlineUploadClaim claim = claimWithFallback(id, sessionId);
        when(heads.resolveHead(id)).thenThrow(new ProviderTransientException("down"));
        assertThat(freezes.freezeIfDue(id, DEADLINE.plusSeconds(30))).isEqualTo(Outcome.NOT_DUE);
        // The sealed commit shows on the provider only after the window: it may have landed late.
        doReturn(Optional.of(SEALED)).when(heads).resolveHead(id);
        clock.set(claim.uploadUntil());

        assertThat(freezes.freezeIfDue(id, claim.uploadUntil())).isEqualTo(Outcome.FROZEN);
        assertThat(row(id).get("submitted_sha")).isEqualTo(FALLBACK);
        assertThat(row(id).get("freeze_head_source")).isEqualTo("DEADLINE_FALLBACK");
    }

    @Test
    void aConfirmationRecordedInTheWindowIsHonouredByALaterSweep() {
        String id = attempt("SUBMIT");
        UUID sessionId = session(id, true);
        DeadlineUploadClaim claim = claimWithFallback(id, sessionId);
        uploads.confirmAccepted(id, sessionId, claim.uploadId());
        when(heads.resolveHead(id)).thenThrow(new ProviderTransientException("down"));

        assertThat(freezes.freezeIfDue(id, claim.uploadUntil().plusSeconds(600))).isEqualTo(Outcome.FROZEN);
        assertThat(row(id).get("submitted_sha")).isEqualTo(SEALED);
    }

    @Test
    void aConfirmationAfterTheFallbackFreezeIsRefusedAndChangesNothing() {
        String id = attempt("SUBMIT");
        UUID sessionId = session(id, true);
        DeadlineUploadClaim claim = claimWithFallback(id, sessionId);
        when(heads.resolveHead(id)).thenReturn(Optional.of(FALLBACK));
        assertThat(freezes.freezeIfDue(id, claim.uploadUntil())).isEqualTo(Outcome.FROZEN);

        assertThatThrownBy(() -> uploads.confirmAccepted(id, sessionId, claim.uploadId()))
                .isInstanceOf(DeadlineUploadRefusedException.class);
        assertThat(row(id).get("submitted_sha")).isEqualTo(FALLBACK);
    }

    @Test
    void anOptedInAttemptWithoutClaimWaitsForItsWindowThenUsesTheProviderHead() {
        String id = attempt("SUBMIT");
        session(id, true);
        when(heads.resolveHead(anyString())).thenReturn(Optional.of(LATER));

        assertThat(freezes.freezeIfDue(id, DEADLINE.plusSeconds(10))).isEqualTo(Outcome.NOT_DUE);
        assertThat(freezes.freezeIfDue(id, DEADLINE.plusSeconds(180))).isEqualTo(Outcome.FROZEN);
        assertThat(row(id).get("freeze_head_source")).isEqualTo("PROVIDER_HEAD");
    }

    @Test
    void legacyAndNotOptedInAttemptsFreezeAtTheDeadlineAsBefore() {
        String legacy = attempt("SUBMIT");
        session(legacy, false);
        String noPolicy = attempt(null);
        session(noPolicy, true);
        when(heads.resolveHead(anyString())).thenReturn(Optional.of(LATER));

        assertThat(freezes.freezeIfDue(legacy, DEADLINE)).isEqualTo(Outcome.FROZEN);
        assertThat(freezes.freezeIfDue(noPolicy, DEADLINE)).isEqualTo(Outcome.FROZEN);
        assertThat(row(legacy).get("freeze_head_source")).isEqualTo("PROVIDER_HEAD");
    }

    @Test
    void theManualSubmitCannotFreezeAnOptedInAttemptAfterItsDeadline() {
        String id = attempt("SUBMIT");
        UUID sessionId = session(id, true);
        SessionPrincipal principal = new SessionPrincipal(sessionId, id, "student", "key", "spki",
                Set.of(SessionScope.SUBMIT));

        assertThatThrownBy(() -> submits.submit(principal, id)).isInstanceOf(AttemptNotActiveException.class);
        clock.set(DEADLINE.plus(Duration.ofHours(1)));
        assertThatThrownBy(() -> submits.submit(principal, id)).isInstanceOf(AttemptNotActiveException.class);
        verify(workspace, never()).resolveDeliveryHeadSha(any());
        verify(publisher, never()).publishAttemptFinalized(any());
    }

    @Test
    void afterTheDeadlineFreezeTheManualSubmitReturnsTheExistingReceipt() {
        String id = attempt("SUBMIT");
        UUID sessionId = session(id, true);
        DeadlineUploadClaim claim = claimWithFallback(id, sessionId);
        uploads.confirmAccepted(id, sessionId, claim.uploadId());
        freezes.freezeIfDue(id, DEADLINE.plusSeconds(30));
        SessionPrincipal principal = new SessionPrincipal(sessionId, id, "student", "key", "spki",
                Set.of(SessionScope.SUBMIT));

        AssessmentSubmitResult receipt = submits.submit(principal, id);

        assertThat(receipt.alreadyFrozen()).isTrue();
        assertThat(receipt.submittedSha()).isEqualTo(SEALED);
        assertThat(receipt.mode()).isEqualTo(AssessmentSubmitResult.MODE_AUTO_DEADLINE);
        assertThat(receipt.frozenAt()).isEqualTo(DEADLINE);
    }
}
