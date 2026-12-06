package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.application.DeadlineUploadClaimService.DeadlineUploadClaim;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptDeadlinePort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionLiveness;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionScope;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionState;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.DeadlineUploadRefusedException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.DeadlineUploadRefusedException.Reason;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DeadlineUploadProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DeadlineUploadClaimEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DeadlineUploadClaimJpaRepository;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.SessionStore;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock.MockAttemptDeadlineAdapter;
import ar.edu.utn.frc.tup.p4.entities.AttemptTemplateBindingEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.AttemptTemplateBindingJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeTypeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LanguageJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.support.Concurrently;
import ar.edu.utn.frc.tup.p4.support.MutableClock;
import ar.edu.utn.frc.tup.p4.workspace.application.AttemptBranchHeadResolver;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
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
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The deadline upload claim on H2 with the real repositories and a fixed clock: who may reserve a sealed commit,
 * and that the reservation is immutable.
 */
@SpringBootTest(properties = {
        "app.assessment.enabled=true",
        "app.assessment.mock.enabled=true",
        "app.assessment.pairing-pepper-ref=inline:test-pepper",
        "app.assessment.deadline-upload.enabled=true"})
class DeadlineUploadClaimIntegrationTest {

    private static final Instant DEADLINE = Instant.parse("2026-11-20T12:00:00Z");

    private static final String SHA = "a".repeat(40);

    private static final String OTHER_SHA = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";

    @Autowired
    private DeadlineUploadClaimService service;

    @Autowired
    private DeadlineUploadClaimJpaRepository claims;

    @Autowired
    private SessionStore sessions;

    @Autowired
    private MutableClock clock;

    @Autowired
    private AssessmentProperties assessment;

    @Autowired
    private AttemptDeadlinePort deadlines;

    @Autowired
    private MockAttemptDeadlineAdapter mockDeadlines;

    @Autowired
    private DeliveryHeadReader headReader;

    @MockitoBean
    private AttemptBranchHeadResolver heads;

    @MockitoBean
    private AttemptTemplateBindingJpaRepository bindings;

    private final AttemptTemplateBindingEntity binding = mock(AttemptTemplateBindingEntity.class);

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
        when(heads.resolveHead(anyString())).thenReturn(Optional.empty());
    }

    private String attempt(String policy, String mode) {
        String id = fixture.createAttempt("student-" + System.nanoTime()).getId();
        jdbc.update("UPDATE attempts SET deadline = ?, on_time_limit = ?, attempt_mode = ? WHERE attempt_id = ?",
                Timestamp.from(DEADLINE), policy, mode, id);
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

    private static Reason refusal(Runnable call) {
        try {
            call.run();
        } catch (DeadlineUploadRefusedException refused) {
            return refused.reason();
        }
        throw new AssertionError("The claim was not refused");
    }

    @Test
    void anOptedInPracticeSubmitAttemptReservesItsSealedCommitWithinTheWindow() {
        String attemptId = attempt("SUBMIT", "PRACTICE");
        UUID sessionId = session(attemptId, true);

        DeadlineUploadClaim claim = service.claim(attemptId, sessionId, SHA);

        assertThat(claim.commitSha()).isEqualTo(SHA);
        assertThat(claim.uploadUntil()).isEqualTo(DEADLINE.plusSeconds(180));
        assertThat(claims.findById(attemptId)).get()
                .satisfies(stored -> assertThat(stored.getSessionId()).isEqualTo(sessionId));
    }

    @Test
    void replayingTheSameRequestReturnsTheSameClaim() {
        String attemptId = attempt("SUBMIT", "PRACTICE");
        UUID sessionId = session(attemptId, true);
        DeadlineUploadClaim first = service.claim(attemptId, sessionId, SHA);
        clock.set(DEADLINE.plusSeconds(60));

        DeadlineUploadClaim replay = service.claim(attemptId, sessionId, SHA);

        assertThat(replay).isEqualTo(first);
        assertThat(claims.count()).isPositive();
    }

    @Test
    void concurrentClaimsOfTheSameCommitShareOneClaimAndAnotherCommitNeverOverwritesIt() throws Exception {
        String attemptId = attempt("SUBMIT", "PRACTICE");
        UUID sessionId = session(attemptId, true);

        List<Object> same = Concurrently.run(4, () -> service.claim(attemptId, sessionId, SHA));
        List<Object> other = Concurrently.run(4, () -> service.claim(attemptId, sessionId, OTHER_SHA));

        DeadlineUploadClaimEntity stored = claims.findById(attemptId).orElseThrow();
        assertThat(same).allSatisfy(outcome -> assertThat(outcome).isInstanceOf(DeadlineUploadClaim.class)
                .extracting("uploadId").isEqualTo(stored.getUploadId()));
        assertThat(other).allSatisfy(outcome -> assertThat(outcome).isInstanceOf(DeadlineUploadRefusedException.class));
        assertThat(stored.getCommitSha()).isEqualTo(SHA);
    }

    @Test
    void aSecondCommitIsRefusedAndTheFirstClaimStays() {
        String attemptId = attempt("SUBMIT", "PRACTICE");
        UUID sessionId = session(attemptId, true);
        DeadlineUploadClaim first = service.claim(attemptId, sessionId, SHA);

        assertThat(refusal(() -> service.claim(attemptId, sessionId, OTHER_SHA))).isEqualTo(Reason.ALREADY_CLAIMED);
        assertThat(claims.findById(attemptId)).get()
                .satisfies(stored -> assertThat(stored.getCommitSha()).isEqualTo(first.commitSha()));
    }

    @Test
    void aReplacedSessionCannotClaim() {
        String attemptId = attempt("SUBMIT", "PRACTICE");
        UUID replaced = UUID.randomUUID();
        session(attemptId, true);

        assertThat(refusal(() -> service.claim(attemptId, replaced, SHA))).isEqualTo(Reason.SESSION_NOT_CURRENT);
    }

    @Test
    void ineligibleAttemptsAndSessionsAreRefused() {
        String exam = attempt("SUBMIT", "ASSESSMENT");
        UUID examSession = session(exam, true);
        String close = attempt("CLOSE", "PRACTICE");
        UUID closeSession = session(close, true);
        String legacy = attempt("SUBMIT", "PRACTICE");
        UUID legacySession = session(legacy, false);

        assertThat(refusal(() -> service.claim(exam, examSession, SHA))).isEqualTo(Reason.NOT_ELIGIBLE);
        assertThat(refusal(() -> service.claim(close, closeSession, SHA))).isEqualTo(Reason.NOT_ELIGIBLE);
        assertThat(refusal(() -> service.claim(legacy, legacySession, SHA))).isEqualTo(Reason.NOT_ELIGIBLE);
        assertThat(claims.existsById(exam) || claims.existsById(close) || claims.existsById(legacy)).isFalse();
    }

    @Test
    void claimsBeforeTheDeadlineOrAfterTheWindowAreRefused() {
        String attemptId = attempt("SUBMIT", "PRACTICE");
        UUID sessionId = session(attemptId, true);

        clock.set(DEADLINE.minusSeconds(1));
        assertThat(refusal(() -> service.claim(attemptId, sessionId, SHA))).isEqualTo(Reason.OUTSIDE_WINDOW);
        clock.set(DEADLINE.plusSeconds(180));
        assertThat(refusal(() -> service.claim(attemptId, sessionId, SHA))).isEqualTo(Reason.OUTSIDE_WINDOW);
        assertThat(claims.existsById(attemptId)).isFalse();
    }

    @Test
    void theUploadUsesTheSameMockedCutoffAsTheFreeze() {
        String attemptId = attempt("SUBMIT", "PRACTICE");
        UUID sessionId = session(attemptId, true);
        Instant movedDeadline = DEADLINE.plusSeconds(30);
        mockDeadlines.override(attemptId, movedDeadline);

        assertThat(service.blocksManualSubmit(attemptId)).isFalse();
        assertThat(refusal(() -> service.claim(attemptId, sessionId, SHA))).isEqualTo(Reason.OUTSIDE_WINDOW);

        clock.set(movedDeadline);
        assertThat(service.blocksManualSubmit(attemptId)).isTrue();
        DeadlineUploadClaim claim = service.claim(attemptId, sessionId, SHA);
        assertThat(claim.uploadUntil()).isEqualTo(movedDeadline.plusSeconds(180));
        assertThat(service.findAuthorizedUpload(attemptId, sessionId, claim.uploadId(), movedDeadline)).contains(claim);
    }

    @Test
    void withTheFeatureOffNothingIsAdvertisedOrReserved() {
        String attemptId = attempt("SUBMIT", "PRACTICE");
        UUID sessionId = session(attemptId, true);
        DeadlineUploadWindowPolicy disabled = new DeadlineUploadWindowPolicy(deadlines,
                new DeadlineUploadProperties(false, Duration.ofSeconds(180)), assessment);
        DeadlineUploadClaimService off = new DeadlineUploadClaimService(attempts, sessions, claims, headReader,
                disabled, clock);

        assertThat(off.uploadUntilOf(attempts.findById(attemptId).orElseThrow(),
                sessions.findById(sessionId).orElseThrow())).isEmpty();
        assertThat(refusal(() -> off.claim(attemptId, sessionId, SHA))).isEqualTo(Reason.NOT_ELIGIBLE);
        assertThat(claims.existsById(attemptId)).isFalse();

        DeadlineUploadClaim existing = service.claim(attemptId, sessionId, SHA);
        assertThat(off.blocksManualSubmit(attemptId)).isTrue();
        assertThat(off.claimOf(attemptId)).isPresent();
        assertThat(off.findAuthorizedUpload(attemptId, sessionId, existing.uploadId(), clock.instant())).isEmpty();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = OTHER_SHA)
    void storesTheFallbackAndKeepsTheConfirmedClaimOnReplay(String fallback) {
        reserveAndConfirm(fallback);
    }

    final String reserveAndConfirm(String fallback) {
        String attemptId = attempt("SUBMIT", "PRACTICE");
        UUID sessionId = session(attemptId, true);
        when(heads.resolveHead(attemptId)).thenReturn(Optional.ofNullable(fallback));

        DeadlineUploadClaim first = service.claim(attemptId, sessionId, SHA);
        service.confirmAccepted(attemptId, sessionId, first.uploadId());
        assertThat(service.claim(attemptId, sessionId, SHA)).isEqualTo(first);

        DeadlineUploadClaimEntity stored = claims.findById(attemptId).orElseThrow();
        assertThat(stored.getFallbackSha()).isEqualTo(fallback);
        assertThat(stored.getConfirmedAt()).isEqualTo(clock.instant());
        return attemptId;
    }

    @Test
    void anUnreadableProviderReservesNothing() {
        String attemptId = attempt("SUBMIT", "PRACTICE");
        UUID sessionId = session(attemptId, true);
        when(heads.resolveHead(attemptId)).thenThrow(new ProviderTransientException("down"));

        assertThat(refusal(() -> service.claim(attemptId, sessionId, SHA))).isEqualTo(Reason.HEAD_UNAVAILABLE);
        assertThat(claims.existsById(attemptId)).isFalse();
    }

    @Test
    void gitAuthorityStandsOnlyForThePendingClaimOfTheSessionInsideTheWindow() {
        String attemptId = attempt("SUBMIT", "PRACTICE");
        UUID sessionId = session(attemptId, true);
        DeadlineUploadClaim claim = service.claim(attemptId, sessionId, SHA);
        Instant inside = DEADLINE.plusSeconds(30);

        assertThat(service.findAuthorizedUpload(attemptId, sessionId, claim.uploadId(), inside)).contains(claim);
        assertThat(service.canIssueGitProof(attemptId, sessionId, inside)).isTrue();
        assertThat(service.findAuthorizedUpload(attemptId, sessionId, UUID.randomUUID(), inside)).isEmpty();
        assertThat(service.findAuthorizedUpload(attemptId, UUID.randomUUID(), claim.uploadId(), inside)).isEmpty();
        assertThat(service.findAuthorizedUpload(attemptId, sessionId, claim.uploadId(), DEADLINE.minusSeconds(1)))
                .isEmpty();
        assertThat(service.canIssueGitProof(attemptId, sessionId, claim.uploadUntil())).isFalse();
    }

    @Test
    void aConfirmedClaimIsFinalAndGrantsNoFurtherWrite() {
        String attemptId = attempt("SUBMIT", "PRACTICE");
        UUID sessionId = session(attemptId, true);
        DeadlineUploadClaim claim = service.claim(attemptId, sessionId, SHA);

        service.confirmAccepted(attemptId, sessionId, claim.uploadId());
        Instant confirmedAt = claims.findById(attemptId).orElseThrow().getConfirmedAt();
        clock.set(DEADLINE.plusSeconds(90));
        service.confirmAccepted(attemptId, sessionId, claim.uploadId());

        assertThat(confirmedAt).isEqualTo(DEADLINE.plusSeconds(5));
        assertThat(claims.findById(attemptId).orElseThrow().getConfirmedAt()).isEqualTo(confirmedAt);
        assertThat(service.findAuthorizedUpload(attemptId, sessionId, claim.uploadId(), DEADLINE.plusSeconds(91)))
                .isEmpty();
        assertThat(refusal(() -> service.confirmAccepted(attemptId, UUID.randomUUID(), claim.uploadId())))
                .isEqualTo(Reason.NOT_ELIGIBLE);
    }

    @Test
    void aConfirmationAfterTheWindowIsRefused() {
        String attemptId = attempt("SUBMIT", "PRACTICE");
        UUID sessionId = session(attemptId, true);
        DeadlineUploadClaim claim = service.claim(attemptId, sessionId, SHA);
        clock.set(claim.uploadUntil());

        assertThat(refusal(() -> service.confirmAccepted(attemptId, sessionId, claim.uploadId())))
                .isEqualTo(Reason.OUTSIDE_WINDOW);
        assertThat(claims.findById(attemptId).orElseThrow().getConfirmedAt()).isNull();
    }

    @Test
    void aMalformedCommitIsRefused() {
        String attemptId = attempt("SUBMIT", "PRACTICE");
        UUID sessionId = session(attemptId, true);

        assertThatThrownBy(() -> service.claim(attemptId, sessionId, "HEAD"))
                .isInstanceOf(DeadlineUploadRefusedException.class);
        assertThat(refusal(() -> service.claim(attemptId, sessionId, "0".repeat(40)))).isEqualTo(Reason.NOT_ELIGIBLE);
        assertThat(refusal(() -> service.claim(attemptId, sessionId, "0".repeat(64)))).isEqualTo(Reason.NOT_ELIGIBLE);
        assertThat(claims.existsById(attemptId)).isFalse();
    }

    @Test
    void theWindowNeverCrossesTheAbsoluteDeadlineOfTheAttempt() {
        String attemptId = attempt("SUBMIT", "PRACTICE");
        UUID sessionId = session(attemptId, true);
        jdbc.update("UPDATE attempts SET absolute_deadline = ? WHERE attempt_id = ?",
                Timestamp.from(DEADLINE.plusSeconds(60)), attemptId);

        assertThat(service.claim(attemptId, sessionId, SHA).uploadUntil()).isEqualTo(DEADLINE.plusSeconds(60));
    }

    @Test
    void theStarterCommitIsNotADelivery() {
        String attemptId = attempt("SUBMIT", "PRACTICE");
        UUID sessionId = session(attemptId, true);
        when(bindings.findById(attemptId)).thenReturn(Optional.of(binding));
        when(binding.getWorkspaceCommitSha()).thenReturn(SHA);

        assertThat(refusal(() -> service.claim(attemptId, sessionId, SHA))).isEqualTo(Reason.NOT_ELIGIBLE);
        assertThat(claims.existsById(attemptId)).isFalse();
    }

    @Test
    void gitAuthorityEndsWhenTheSessionTokenExpires() {
        String attemptId = attempt("SUBMIT", "PRACTICE");
        UUID sessionId = session(attemptId, true);
        DeadlineUploadClaim claim = service.claim(attemptId, sessionId, SHA);
        jdbc.update("UPDATE assessment_sessions SET token_expires_at = ? WHERE session_id = ?",
                Timestamp.from(DEADLINE.plusSeconds(20)), sessionId);

        assertThat(service.canIssueGitProof(attemptId, sessionId, DEADLINE.plusSeconds(19))).isTrue();
        assertThat(service.findAuthorizedUpload(attemptId, sessionId, claim.uploadId(), DEADLINE.plusSeconds(20)))
                .isEmpty();
    }
}
