package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptClosePort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionLiveness;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionState;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.SessionStore;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.AttemptActivationRequest;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.AttemptActivationResponse;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.AttemptAnswerSource;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.support.MutableClock;
import ar.edu.utn.frc.tup.p4.support.SessionPropertiesFixture;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.AttemptProvisioningProperties;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AttemptActivationServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-02T12:00:00Z");
    private static final String ATTEMPT = "attempt-1";
    private static final String STUDENT = "student-1";
    private static final String COURSE = "course-1";
    private static final String KEY = "activation-key";

    private final AttemptJpaRepository attempts = mock(AttemptJpaRepository.class);
    private final SessionStore sessions = mock(SessionStore.class);
    private final SessionLivenessService liveness = mock(SessionLivenessService.class);
    private final AttemptClosePort closes = mock(AttemptClosePort.class);
    private final AttemptProvisioningProperties provisioning = new AttemptProvisioningProperties();
    private final MutableClock clock = new MutableClock(NOW);
    private final AssessmentProperties properties = new AssessmentProperties(Duration.ofMinutes(5),
            "tpi-assessment", "inline:pepper", 10, Duration.ofHours(1),
            new AssessmentProperties.Mock(false, Set.of(), Duration.ofHours(2)),
            SessionPropertiesFixture.defaults(), true);
    private final AttemptActivationService service = new AttemptActivationService(attempts, sessions, liveness,
            closes, properties, provisioning, clock);

    private AttemptEntity attempt;

    @BeforeEach
    void setUp() {
        attempt = AttemptEntity.builder()
                .id(ATTEMPT)
                .studentId(STUDENT)
                .organizationId(UUID.randomUUID())
                .practicalChallenge(PracticalChallengeEntity.builder().id("challenge-1").courseId(COURSE).build())
                .provisioningStatus(ProvisioningStatus.READY)
                .provisioningUpdatedAt(NOW.minusSeconds(10))
                .activationRequired(true)
                .creationDatetime(NOW.minusSeconds(60))
                .build();
        when(attempts.findByIdForUpdate(ATTEMPT)).thenReturn(Optional.of(attempt));
        when(attempts.saveAndFlush(attempt)).thenReturn(attempt);
        when(closes.closeOf(attempt)).thenReturn(Optional.empty());
        when(liveness.threshold(NOW)).thenReturn(NOW.minusSeconds(60));
    }

    private AttemptActivationRequest request(String key, Instant deadline, String session) {
        return new AttemptActivationRequest(ATTEMPT, STUDENT, COURSE, NOW, deadline, key, session, null, null);
    }

    private AttemptActivationRequest lateRequest(Instant startedAt, Instant deadline, String policy,
            Instant lateUntil) {
        return new AttemptActivationRequest(ATTEMPT, STUDENT, COURSE, startedAt, deadline, KEY, null, policy,
                lateUntil);
    }

    private AssessmentSessionEntity connectedSession() {
        return AssessmentSessionEntity.builder().id(UUID.randomUUID()).attemptId(ATTEMPT).studentId(STUDENT)
                .activeAttemptId(ATTEMPT).state(SessionState.ACTIVE).liveness(SessionLiveness.ONLINE)
                .tokenExpiresAt(NOW.plusSeconds(600)).lastSignalAt(NOW.minusSeconds(5)).createdAt(NOW.minusSeconds(60))
                .build();
    }

    @Test
    void appliesTheAuthoritativePairOnceAndReplaysIt() {
        AssessmentSessionEntity session = connectedSession();
        when(sessions.lockActive(ATTEMPT)).thenReturn(Optional.of(session));

        AttemptActivationResponse first = service.activate(ATTEMPT, request(KEY, NOW.plusSeconds(3600),
                session.getId().toString()));
        AttemptActivationResponse replay = service.activate(ATTEMPT, request(KEY, NOW.plusSeconds(3600),
                session.getId().toString()));

        assertThat(first.alreadyActivated()).isFalse();
        assertThat(first.activationKey()).isEqualTo(KEY);
        assertThat(first.startedAt()).isEqualTo(NOW);
        assertThat(first.activatedAt()).isEqualTo(NOW);
        assertThat(replay.alreadyActivated()).isTrue();
        assertThat(replay.startedAt()).isEqualTo(NOW);
        assertThat(attempt.getDeadline()).isEqualTo(NOW.plusSeconds(3600));
    }

    @Test
    void refusesADifferentActivationIdentityAfterActivation() {
        when(sessions.lockActive(ATTEMPT)).thenReturn(Optional.of(connectedSession()));
        service.activate(ATTEMPT, request(KEY, null, null));

        assertThatThrownBy(() -> service.activate(ATTEMPT, request("other-key", null, null)))
                .isInstanceOfSatisfying(AttemptActivationService.ActivationRefused.class, refusal -> {
                    assertThat(refusal.getCode()).isEqualTo(PracticalErrorCode.PRACTICAL_ALREADY_ACTIVATED);
                    assertThat(refusal.isRetryable()).isFalse();
                });
    }

    /**
     * An attempt whose challenge belongs to another course than the one the Motor opened it for: the challenge keeps
     * its catalog course, the Motor keeps the course (or cohort) of the student, and sends the second one.
     */
    private void attemptRequestedFor(String requestedCourse, String challengeCourse) {
        attempt = AttemptEntity.builder().id(ATTEMPT).studentId(STUDENT).organizationId(UUID.randomUUID())
                .requestedCourseId(requestedCourse)
                .practicalChallenge(PracticalChallengeEntity.builder().id("challenge-1").courseId(challengeCourse)
                        .build())
                .provisioningStatus(ProvisioningStatus.READY).provisioningUpdatedAt(NOW.minusSeconds(10))
                .activationRequired(true).creationDatetime(NOW.minusSeconds(60)).build();
        when(attempts.findByIdForUpdate(ATTEMPT)).thenReturn(Optional.of(attempt));
        when(attempts.saveAndFlush(attempt)).thenReturn(attempt);
        when(closes.closeOf(attempt)).thenReturn(Optional.empty());
    }

    @Test
    void activatesWithTheCourseTheAttemptWasRequestedWithEvenWhenTheChallengeBelongsToAnotherCourse() {
        // The Motor activates with the course it opened the attempt with (the value Practical returned to it as
        // requested_course_id) and refuses to continue when they differ; the course of the challenge is another
        // datum, so comparing against it kept every asynchronous activation in a 409 loop.
        attemptRequestedFor(COURSE, "course-of-the-challenge");
        when(sessions.lockActive(ATTEMPT)).thenReturn(Optional.of(connectedSession()));

        AttemptActivationResponse response = service.activate(ATTEMPT, request(KEY, null, null));

        assertThat(response.alreadyActivated()).isFalse();
        assertThat(response.activationKey()).isEqualTo(KEY);
        assertThat(attempt.getActivatedAt()).isEqualTo(NOW);
    }

    @Test
    void refusesACourseThatIsNotTheOneTheAttemptWasRequestedWith() {
        attemptRequestedFor("course-it-was-opened-for", "course-of-the-challenge");
        when(sessions.lockActive(ATTEMPT)).thenReturn(Optional.of(connectedSession()));

        // COURSE is neither the requested course nor, here, the one of the challenge.
        assertThatThrownBy(() -> service.activate(ATTEMPT, request(KEY, null, null)))
                .isInstanceOfSatisfying(AttemptActivationService.ActivationRefused.class, refusal -> {
                    assertThat(refusal.getCode()).isEqualTo(PracticalErrorCode.PRACTICAL_ALREADY_ACTIVATED);
                    assertThat(refusal.getMessage()).contains("activation identity does not match");
                });
        assertThat(attempt.getActivatedAt()).isNull();
    }

    @Test
    void fallsBackToTheCourseOfTheChallengeWhenTheAttemptKeptNoRequestedCourse() {
        attemptRequestedFor(null, "course-of-the-challenge");
        when(sessions.lockActive(ATTEMPT)).thenReturn(Optional.of(connectedSession()));

        // COURSE is not the course of the challenge, so an attempt with nothing else to compare is still refused.
        assertThatThrownBy(() -> service.activate(ATTEMPT, request(KEY, null, null)))
                .isInstanceOfSatisfying(AttemptActivationService.ActivationRefused.class, refusal ->
                        assertThat(refusal.getCode()).isEqualTo(PracticalErrorCode.PRACTICAL_ALREADY_ACTIVATED));
    }

    @Test
    void refusesPressureBeforeReadyAsRetryablePending() {
        attempt = AttemptEntity.builder().id(ATTEMPT).studentId(STUDENT).organizationId(UUID.randomUUID())
                .practicalChallenge(PracticalChallengeEntity.builder().id("challenge-1").courseId(COURSE).build())
                .provisioningStatus(ProvisioningStatus.PROVISIONING).activationRequired(true)
                .creationDatetime(NOW.minusSeconds(30)).build();
        when(attempts.findByIdForUpdate(ATTEMPT)).thenReturn(Optional.of(attempt));

        assertThatThrownBy(() -> service.activate(ATTEMPT, request(KEY, null, null)))
                .isInstanceOfSatisfying(AttemptActivationService.ActivationRefused.class, refusal -> {
                    assertThat(refusal.getCode()).isEqualTo(PracticalErrorCode.PRACTICAL_ACTIVATION_PENDING);
                    assertThat(refusal.isRetryable()).isTrue();
                });
    }

    @Test
    void refusesActivationWithoutACurrentlyConnectedDesktop() {
        when(sessions.lockActive(ATTEMPT)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.activate(ATTEMPT, request(KEY, null, null)))
                .isInstanceOfSatisfying(AttemptActivationService.ActivationRefused.class, refusal ->
                        assertThat(refusal.getCode())
                                .isEqualTo(PracticalErrorCode.PRACTICAL_DESKTOP_NOT_CONNECTED));
    }

    @Test
    void withTheReadySignalRequiredAConnectedDesktopStillPreparingIsRefusedAsRetryable() {
        service.setRequireDesktopReady(true);
        AssessmentSessionEntity session = connectedSession();
        when(sessions.lockActive(ATTEMPT)).thenReturn(Optional.of(session));
        when(sessions.activeOf(ATTEMPT)).thenReturn(Optional.of(session));
        assertThat(service.desktopActivatable(service.connectionOf(ATTEMPT))).isFalse();

        assertThatThrownBy(() -> service.activate(ATTEMPT, request(KEY, null, session.getId().toString())))
                .isInstanceOfSatisfying(AttemptActivationService.ActivationRefused.class, refusal -> {
                    assertThat(refusal.getCode()).isEqualTo(PracticalErrorCode.PRACTICAL_DESKTOP_NOT_CONNECTED);
                    assertThat(refusal.isRetryable()).isTrue();
                    assertThat(refusal.getExtensions()).containsEntry("desktop_ready", false)
                            .containsEntry("desktop_connection", AttemptConnectionState.CONNECTED);
                });
        assertThat(attempt.isActivated()).isFalse();
    }

    @Test
    void withTheReadySignalRequiredAConnectedAndReadyDesktopActivates() {
        service.setRequireDesktopReady(true);
        AssessmentSessionEntity session = connectedSession();
        session.recordDesktopReady(NOW.minusSeconds(2));
        when(sessions.lockActive(ATTEMPT)).thenReturn(Optional.of(session));
        when(sessions.activeOf(ATTEMPT)).thenReturn(Optional.of(session));
        assertThat(service.desktopActivatable(service.connectionOf(ATTEMPT))).isTrue();

        AttemptActivationResponse activation = service.activate(ATTEMPT,
                request(KEY, NOW.plusSeconds(3600), session.getId().toString()));

        assertThat(activation.alreadyActivated()).isFalse();
        assertThat(attempt.getDeadline()).isEqualTo(NOW.plusSeconds(3600));
    }

    @Test
    void withoutTheReadySignalRequiredAConnectedDesktopActivatesAsBefore() {
        AssessmentSessionEntity session = connectedSession();
        when(sessions.lockActive(ATTEMPT)).thenReturn(Optional.of(session));
        when(sessions.activeOf(ATTEMPT)).thenReturn(Optional.of(session));
        assertThat(service.desktopActivatable(service.connectionOf(ATTEMPT))).isTrue();

        assertThat(service.activate(ATTEMPT, request(KEY, null, session.getId().toString())).alreadyActivated())
                .isFalse();
    }

    @Test
    void withTheReadySignalRequiredAnAttemptThatDidNotAskForActivationNeverNeedsIt() {
        // The Engine with its asynchronous opening off: the attempt does not ask for activation, so no
        // desktop (and no readiness) is required, whatever the flag says.
        service.setRequireDesktopReady(true);
        AttemptEntity synchronous = AttemptEntity.builder().id(ATTEMPT).studentId(STUDENT)
                .organizationId(UUID.randomUUID())
                .practicalChallenge(PracticalChallengeEntity.builder().id("challenge-1").courseId(COURSE).build())
                .provisioningStatus(ProvisioningStatus.READY).provisioningUpdatedAt(NOW.minusSeconds(10))
                .activationRequired(false).creationDatetime(NOW.minusSeconds(60)).build();

        assertThat(service.desktopRequired(synchronous)).isFalse();
    }

    @Test
    void aReadySignalNeverMakesADisconnectedDesktopActivatable() {
        service.setRequireDesktopReady(true);
        AssessmentSessionEntity session = connectedSession();
        session.recordDesktopReady(NOW.minusSeconds(2));
        when(liveness.threshold(NOW)).thenReturn(NOW);
        when(sessions.activeOf(ATTEMPT)).thenReturn(Optional.of(session));

        assertThat(service.desktopActivatable(service.connectionOf(ATTEMPT))).isFalse();
    }

    @Test
    void refusesAReplacedDesktopSession() {
        AssessmentSessionEntity session = connectedSession();
        when(sessions.lockActive(ATTEMPT)).thenReturn(Optional.of(session));

        assertThatThrownBy(() -> service.activate(ATTEMPT, request(KEY, null, "another-session")))
                .isInstanceOfSatisfying(AttemptActivationService.ActivationRefused.class, refusal ->
                        assertThat(refusal.getCode())
                                .isEqualTo(PracticalErrorCode.PRACTICAL_DESKTOP_SESSION_CHANGED));
    }

    @Test
    void refusesAnExpiredAbsoluteDeadline() {
        attempt = AttemptEntity.builder().id(ATTEMPT).studentId(STUDENT).organizationId(UUID.randomUUID())
                .practicalChallenge(PracticalChallengeEntity.builder().id("challenge-1").courseId(COURSE).build())
                .provisioningStatus(ProvisioningStatus.READY).provisioningUpdatedAt(NOW.minusSeconds(10))
                .activationRequired(true).absoluteDeadline(NOW.minusSeconds(1)).creationDatetime(NOW.minusSeconds(60))
                .build();
        when(attempts.findByIdForUpdate(ATTEMPT)).thenReturn(Optional.of(attempt));
        when(sessions.lockActive(ATTEMPT)).thenReturn(Optional.of(connectedSession()));

        assertThatThrownBy(() -> service.activate(ATTEMPT, request(KEY, null, null)))
                .isInstanceOfSatisfying(AttemptActivationService.ActivationRefused.class, refusal ->
                        assertThat(refusal.getCode())
                                .isEqualTo(PracticalErrorCode.PRACTICAL_ACTIVATION_DEADLINE_PASSED));
    }

    @Test
    void refusesATechnicallyAbortedAttempt() {
        attempt.recordTechnicalAbort("abort-key", "PREPARATION_TIMEOUT", NOW, "technical-abort");

        assertThatThrownBy(() -> service.activate(ATTEMPT, request(KEY, null, null)))
                .isInstanceOfSatisfying(AttemptActivationService.ActivationRefused.class, refusal ->
                        assertThat(refusal.getCode())
                                .isEqualTo(PracticalErrorCode.PRACTICAL_ATTEMPT_TECHNICALLY_ABORTED));
    }

    /** An inline attempt the Motor opened asynchronously: no repository, no desktop, answer in the row. */
    private AttemptEntity optedInInlineAttempt() {
        return AttemptEntity.builder().id(ATTEMPT).studentId(STUDENT).organizationId(UUID.randomUUID())
                .practicalChallenge(PracticalChallengeEntity.builder().id("challenge-1").courseId(COURSE).build())
                .inlineGradingVersionId(UUID.randomUUID()).answerSource(AttemptAnswerSource.INLINE)
                .activationRequired(true).creationDatetime(NOW.minusSeconds(5)).build();
    }

    @Test
    void activatesAnOptedInInlineAttemptWithoutADesktopAndRecordsItsDeadline() {
        attempt = optedInInlineAttempt();
        when(attempts.findByIdForUpdate(ATTEMPT)).thenReturn(Optional.of(attempt));
        when(attempts.saveAndFlush(attempt)).thenReturn(attempt);
        when(closes.closeOf(attempt)).thenReturn(Optional.empty());
        when(sessions.lockActive(ATTEMPT)).thenReturn(Optional.empty());
        assertThat(service.desktopRequired(attempt)).isFalse();
        assertThat(service.activationState(attempt)).isEqualTo("PENDING");
        assertThat(service.dataPlaneAllowed(attempt, false)).isFalse();

        AttemptActivationResponse activation = service.activate(ATTEMPT, request(KEY, NOW.plusSeconds(5400), null));

        assertThat(activation.dataPlaneAllowed()).isTrue();
        assertThat(activation.deadline()).isEqualTo(NOW.plusSeconds(5400));
        assertThat(attempt.getDeadline()).isEqualTo(NOW.plusSeconds(5400));
        assertThat(attempt.awaitsActivation()).isFalse();
        assertThat(service.activationState(attempt)).isEqualTo("ACTIVE");
        assertThat(service.desktopRequired(attempt)).isFalse();
    }

    @Test
    void anOptedInPeerReviewAttemptNeverRequiresADesktop() {
        AttemptEntity review = AttemptEntity.builder().id("review").vpcrContentVersionId(UUID.randomUUID())
                .activationRequired(true).build();

        assertThat(service.desktopRequired(review)).isFalse();
        assertThat(service.desktopRequired(attempt)).isTrue();
    }

    @Test
    void boundsThePreparationAndTheDesktopWaitWithExistingTtls() {
        AttemptEntity preparing = AttemptEntity.builder().id("p").provisioningStatus(ProvisioningStatus.PROVISIONING)
                .creationDatetime(NOW.minusSeconds(30)).build();
        assertThat(service.preparationDeadlineAt(preparing)).isEqualTo(NOW.minusSeconds(30).plusSeconds(120));

        assertThat(service.technicalDeadlineAt(attempt))
                .isEqualTo(NOW.minusSeconds(10).plus(properties.session().tokenTtl()));

        AttemptEntity earlierAbsolute = AttemptEntity.builder().id("a")
                .provisioningStatus(ProvisioningStatus.READY).provisioningUpdatedAt(NOW.minusSeconds(10))
                .activationRequired(true).absoluteDeadline(NOW.plusSeconds(60)).creationDatetime(NOW.minusSeconds(60))
                .build();
        assertThat(service.technicalDeadlineAt(earlierAbsolute)).isEqualTo(NOW.plusSeconds(60));
    }

    @Test
    void activationWithMarkLateRecordsLateCloseAndCapsSessionAtIt() {
        AssessmentSessionEntity session = connectedSession();
        when(sessions.lockActive(ATTEMPT)).thenReturn(Optional.of(session));
        Instant deadline = NOW.plusSeconds(3600);
        Instant lateUntil = deadline.plus(Duration.ofHours(48));

        service.activate(ATTEMPT, lateRequest(NOW, deadline, "MARK_LATE", lateUntil));

        assertThat(attempt.getDeadline()).isEqualTo(deadline);
        assertThat(attempt.getLateCloseAt()).isEqualTo(lateUntil.minus(Duration.ofMinutes(10)));
        assertThat(session.getTotalDeadlineAt()).isEqualTo(lateUntil.minus(Duration.ofMinutes(10)));
    }

    @Test
    void activationPastAcademicDeadlineIsAcceptedWhenLateWindowIsOpen() {
        when(sessions.lockActive(ATTEMPT)).thenReturn(Optional.of(connectedSession()));

        AttemptActivationResponse response = service.activate(ATTEMPT, lateRequest(NOW.minusSeconds(7200),
                NOW.minusSeconds(3600), "MARK_LATE", NOW.plus(Duration.ofHours(47))));

        assertThat(response.alreadyActivated()).isFalse();
        assertThat(attempt.acceptsLateDelivery()).isTrue();
    }

    @Test
    void activationPastLateCloseIsRefused() {
        when(sessions.lockActive(ATTEMPT)).thenReturn(Optional.of(connectedSession()));

        assertThatThrownBy(() -> service.activate(ATTEMPT, lateRequest(NOW.minus(Duration.ofHours(50)),
                NOW.minus(Duration.ofHours(49)), "MARK_LATE", NOW.plus(Duration.ofMinutes(5)))))
                .isInstanceOfSatisfying(AttemptActivationService.ActivationRefused.class, refusal ->
                        assertThat(refusal.getCode()).isEqualTo(PracticalErrorCode.PRACTICAL_ACTIVATION_DEADLINE_PASSED));
    }

    @Test
    void activationWithoutPolicyKeepsRefusingAfterDeadline() {
        when(sessions.lockActive(ATTEMPT)).thenReturn(Optional.of(connectedSession()));

        assertThatThrownBy(() -> service.activate(ATTEMPT, lateRequest(NOW.minusSeconds(7200),
                NOW.minusSeconds(3600), null, null)))
                .isInstanceOfSatisfying(AttemptActivationService.ActivationRefused.class, refusal ->
                        assertThat(refusal.getCode()).isEqualTo(PracticalErrorCode.PRACTICAL_ACTIVATION_DEADLINE_PASSED));
    }

    @Test
    void replayWithDifferentLateUntilIsStillAlreadyActivated() {
        when(sessions.lockActive(ATTEMPT)).thenReturn(Optional.of(connectedSession()));
        Instant deadline = NOW.plusSeconds(3600);
        Instant firstLateUntil = deadline.plus(Duration.ofHours(48));
        service.activate(ATTEMPT, lateRequest(NOW, deadline, "MARK_LATE", firstLateUntil));

        AttemptActivationResponse replay = service.activate(ATTEMPT, lateRequest(NOW, deadline, "MARK_LATE",
                deadline.plus(Duration.ofHours(24))));

        assertThat(replay.alreadyActivated()).isTrue();
        assertThat(attempt.getLateUntil()).isEqualTo(firstLateUntil);
        assertThat(attempt.getLateCloseAt()).isEqualTo(firstLateUntil.minus(Duration.ofMinutes(10)));
    }

    @Test
    void unknownOnTimeLimitIsTreatedAsAbsent() {
        when(sessions.lockActive(ATTEMPT)).thenReturn(Optional.of(connectedSession()));
        Instant deadline = NOW.plusSeconds(3600);

        service.activate(ATTEMPT, lateRequest(NOW, deadline, "EXTEND", deadline.plus(Duration.ofHours(48))));

        assertThat(attempt.getOnTimeLimit()).isNull();
        assertThat(attempt.getLateCloseAt()).isNull();
        assertThat(attempt.getDeadline()).isEqualTo(deadline);
    }

    @Test
    void activationCapsTheLateWindowAtTheConfiguredMaximum() {
        service.setMaxLateWindow(Duration.ofHours(24));
        AssessmentSessionEntity session = connectedSession();
        when(sessions.lockActive(ATTEMPT)).thenReturn(Optional.of(session));
        Instant deadline = NOW.plusSeconds(3600);

        service.activate(ATTEMPT, lateRequest(NOW, deadline, "MARK_LATE", deadline.plus(Duration.ofHours(48))));

        assertThat(attempt.getLateCloseAt()).isEqualTo(deadline.plus(Duration.ofHours(24)));
        assertThat(session.getTotalDeadlineAt()).isEqualTo(deadline.plus(Duration.ofHours(24)));
    }

    @Test
    void activationPastTheCappedLateWindowIsRefused() {
        service.setMaxLateWindow(Duration.ofHours(1));
        when(sessions.lockActive(ATTEMPT)).thenReturn(Optional.of(connectedSession()));

        assertThatThrownBy(() -> service.activate(ATTEMPT, lateRequest(NOW.minus(Duration.ofHours(3)),
                NOW.minus(Duration.ofHours(2)), "MARK_LATE", NOW.plus(Duration.ofHours(46)))))
                .isInstanceOfSatisfying(AttemptActivationService.ActivationRefused.class, refusal ->
                        assertThat(refusal.getCode()).isEqualTo(PracticalErrorCode.PRACTICAL_ACTIVATION_DEADLINE_PASSED));
    }

    @Test
    void aNonPositiveMaximumLateWindowIsRejected() {
        assertThatThrownBy(() -> service.setMaxLateWindow(Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
