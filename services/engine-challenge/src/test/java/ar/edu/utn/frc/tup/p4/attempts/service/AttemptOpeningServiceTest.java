package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AiPolicy;
import ar.edu.utn.frc.tup.p4.TestOrganizations;

import ar.edu.utn.frc.tup.p4.attempts.integration.AttemptOpeningOperations;
import ar.edu.utn.frc.tup.p4.attempts.integration.AsyncProvisioningProperties;
import ar.edu.utn.frc.tup.p4.attempts.integration.dto.AttemptEligibility;
import ar.edu.utn.frc.tup.p4.attempts.model.AttemptTarget;
import ar.edu.utn.frc.tup.p4.attempts.model.AttemptAvailabilityWindow;
import ar.edu.utn.frc.tup.p4.attempts.model.AttemptOpeningKind;
import ar.edu.utn.frc.tup.p4.attempts.model.NodeCustomParameters;
import ar.edu.utn.frc.tup.p4.attempts.model.OpeningOverrides;
import ar.edu.utn.frc.tup.p4.challenges.service.ContentConfirmation;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptStartRequest;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.ReservedItemResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptProvisioningPhase;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.error.AccountingReservationException;
import ar.edu.utn.frc.tup.p4.shared.error.AccountingReservationRejectedException;
import ar.edu.utn.frc.tup.p4.shared.error.ActiveAttemptExistsException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptOutsideWindowException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProvisioningException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAuthoringEligibilityException;
import ar.edu.utn.frc.tup.p4.shared.error.RoadmapUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.error.StudentNotEligibleException;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;

/**
 * Unit tests covering {@link AttemptOpeningService} orchestration: technical copy draft guards,
 * roadmap eligibility validation, active attempt resumption, content preparation races,
 * and concurrent provisioning conflict recovery.
 */
class AttemptOpeningServiceTest {

    private AttemptOpeningTransactions transactions;
    private AttemptOpeningOperations operations;
    private ContentConfirmation content;
    private RewardSnapshotCapture snapshots;
    private AttemptResumption resumption;
    private AttemptExceptionalClosure exceptionalClosure;
    private CourseAccessClient courseAccess;
    private AttemptOpeningService service;
    private AsyncProvisioningProperties asyncProvisioning;

    private UUID studentId;
    private UUID challengeId;
    private UUID courseId;
    private UUID nodeId;
    private UUID versionId;
    private UUID attemptId;

    @BeforeEach
    void setUp() {
        transactions = mock(AttemptOpeningTransactions.class);
        operations = mock(AttemptOpeningOperations.class);
        content = mock(ContentConfirmation.class);
        snapshots = mock(RewardSnapshotCapture.class);
        resumption = mock(AttemptResumption.class);
        exceptionalClosure = mock(AttemptExceptionalClosure.class);
        courseAccess = mock(CourseAccessClient.class);

        asyncProvisioning = mock(AsyncProvisioningProperties.class);
        when(asyncProvisioning.enabled()).thenReturn(true);
        service = new AttemptOpeningService(transactions, operations, content, snapshots, resumption,
                exceptionalClosure, courseAccess, asyncProvisioning);
        when(courseAccess.hasGitOrganization(any(), any())).thenReturn(true);

        studentId = UUID.randomUUID();
        challengeId = UUID.randomUUID();
        courseId = UUID.randomUUID();
        nodeId = UUID.randomUUID();
        versionId = UUID.randomUUID();
        attemptId = UUID.randomUUID();
    }

    @Test
    void returnsPersistedAsyncIdentityWithoutWaitingForProvisioning() {
        setupEligibleFlow();
        AttemptEntity created = buildAttempt(AttemptStatus.PROVISIONING);
        created.setCountsTowardBudget(false);
        when(snapshots.capture(courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(captured());
        when(transactions.saveProvisioning(any(AttemptTarget.class), any(), any(), any(), anyBoolean()))
                .thenReturn(created);

        AttemptResponse response = service.start(studentId, TestOrganizations.TEST_ORGANIZATION, challengeId,
                new AttemptStartRequest(courseId, nodeId, AttemptType.NORMAL));

        assertThat(response.attemptId()).isEqualTo(created.getId());
        assertThat(response.status()).isEqualTo(AttemptStatus.PROVISIONING);
        assertThat(response.startedAt()).isNull();
        assertThat(response.expiresAt()).isNull();
        verifyNoInteractions(resumption);
    }

    @Test
    void reopeningAsyncIdentityDoesNotRaceTheDurableWorker() {
        AttemptEntity pending = buildAttempt(AttemptStatus.PROVISIONING);
        pending.setCountsTowardBudget(false);
        when(transactions.findCurrent(studentId, challengeId, courseId)).thenReturn(Optional.of(pending));

        AttemptResponse response = service.start(studentId, TestOrganizations.TEST_ORGANIZATION, challengeId,
                new AttemptStartRequest(courseId, nodeId, AttemptType.NORMAL));

        assertThat(response.attemptId()).isEqualTo(pending.getId());
        assertThat(response.status()).isEqualTo(AttemptStatus.PROVISIONING);
        verifyNoInteractions(resumption, operations, snapshots);
    }

    @Test
    void refusesMissingCourseGitBeforePersistenceAndReservation() {
        setupEligibleFlow();
        when(transactions.existingChallengeType(challengeId)).thenReturn(Optional.of(ChallengeType.PRACTICAL));
        when(courseAccess.hasGitOrganization(courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(false);

        assertThatThrownBy(() -> service.start(studentId, TestOrganizations.TEST_ORGANIZATION, challengeId,
                new AttemptStartRequest(courseId, nodeId, AttemptType.NORMAL)))
                .isInstanceOfSatisfying(PracticalAuthoringEligibilityException.class,
                        exception -> assertThat(exception.getCode()).isEqualTo("PRACTICAL_COURSE_GIT_NOT_CONFIGURED"));
        verify(transactions, never()).saveProvisioning(any(AttemptTarget.class), any(), any(), any(), anyBoolean());
        verify(snapshots, never()).capture(any(), any());
        verify(resumption, never()).resume(any());
    }

    @Test
    @DisplayName("Refuses a missing student Git identity before any opening write")
    void refusesMissingStudentGitBeforePersistenceAndReservation() {
        setupEligibleFlow();
        when(transactions.existingChallengeType(challengeId)).thenReturn(Optional.of(ChallengeType.PRACTICAL));
        doThrow(new PracticalAttemptProvisioningException("PRACTICAL_STUDENT_GIT_NOT_CONFIGURED",
                HttpStatus.BAD_GATEWAY, "The student has no Git account configured for the course provider"))
                .when(operations).requireStudentGitEligibility(studentId, courseId, challengeId,
                        TestOrganizations.TEST_ORGANIZATION);

        assertThatThrownBy(() -> service.start(studentId, TestOrganizations.TEST_ORGANIZATION, challengeId,
                new AttemptStartRequest(courseId, nodeId, AttemptType.NORMAL)))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class,
                        exception -> assertThat(exception.getCode())
                                .isEqualTo("PRACTICAL_STUDENT_GIT_NOT_CONFIGURED"));
        verify(operations).requireStudentGitEligibility(studentId, courseId, challengeId,
                TestOrganizations.TEST_ORGANIZATION);
        verify(content, never()).confirmPracticalIfAvailable(any());
        verify(transactions, never()).saveProvisioning(any(AttemptTarget.class), any(), any(), any(), anyBoolean());
        verify(resumption, never()).resume(any());
    }

    @Test
    void skipsStudentGitPreflightWhenAsyncProvisioningIsDisabled() {
        setupEligibleFlow();
        when(asyncProvisioning.enabled()).thenReturn(false);
        when(transactions.existingChallengeType(challengeId)).thenReturn(Optional.of(ChallengeType.PRACTICAL));
        AttemptEntity created = buildAttempt(AttemptStatus.PROVISIONING);
        when(transactions.saveProvisioning(any(AttemptTarget.class), any(), any(), any(), anyBoolean()))
                .thenReturn(created);
        when(resumption.resume(created)).thenReturn(created);

        service.start(studentId, TestOrganizations.TEST_ORGANIZATION, challengeId,
                new AttemptStartRequest(courseId, nodeId, AttemptType.NORMAL));

        verify(operations, never()).requireStudentGitEligibility(any(), any(), any(), any());
        verify(transactions).saveProvisioning(any(AttemptTarget.class), any(), any(), any(), anyBoolean());
    }

    @Test
    @DisplayName("A valid student Git preflight reaches the real attempt identity before remote creation")
    void validStudentGitPreflightAdvancesTheNewOpening() {
        AttemptStartRequest request = new AttemptStartRequest(courseId, nodeId, AttemptType.NORMAL);
        AttemptEntity created = buildAttempt(AttemptStatus.PROVISIONING);

        setupEligibleFlow();
        when(transactions.existingChallengeType(challengeId)).thenReturn(Optional.of(ChallengeType.PRACTICAL));
        when(content.isConfirmed(challengeId)).thenReturn(true);
        when(snapshots.capture(courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(captured());
        when(transactions.saveProvisioning(any(AttemptTarget.class), any(), any(), any(), anyBoolean()))
                .thenReturn(created);
        when(resumption.resume(created)).thenReturn(created);

        service.start(studentId, TestOrganizations.TEST_ORGANIZATION, challengeId, request);

        InOrder order = inOrder(operations, transactions, resumption);
        order.verify(operations).requireStudentGitEligibility(studentId, courseId, challengeId,
                TestOrganizations.TEST_ORGANIZATION);
        order.verify(transactions).saveProvisioning(any(AttemptTarget.class), any(), any(), any(), anyBoolean());
        order.verify(resumption).resume(created);
    }

    @Test
    @DisplayName("Rejects attempt opening when roadmap node identifier is null")
    void rejectsNullRoadmapNode() {
        AttemptStartRequest request = new AttemptStartRequest(courseId, null, AttemptType.NORMAL);

        assertThatThrownBy(() -> service.start(studentId, TestOrganizations.TEST_ORGANIZATION, challengeId, request))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("Roadmap node is required");

        verify(transactions, never()).findCurrent(any(), any(), any());
    }

    @Test
    @DisplayName("Resumes existing current attempt without checking roadmap eligibility")
    void resumesExistingCurrentAttemptWithoutEligibilityCheck() {
        AttemptStartRequest request = new AttemptStartRequest(courseId, nodeId, AttemptType.NORMAL);
        AttemptEntity existing = buildAttempt(AttemptStatus.STARTED);

        when(transactions.findCurrent(studentId, challengeId, courseId))
                .thenReturn(Optional.of(existing));
        when(resumption.resume(existing)).thenReturn(existing);

        AttemptResponse response = service.start(studentId, TestOrganizations.TEST_ORGANIZATION, challengeId, request);

        assertThat(response.attemptId()).isEqualTo(attemptId);
        assertThat(response.status()).isEqualTo(AttemptStatus.STARTED);
        verify(operations, never()).checkEligibility(any(), any(), any());
        verifyNoInteractions(courseAccess);
        verify(transactions, never()).saveProvisioning(any(AttemptTarget.class),
                any(),
                any(),
                any(),
                anyBoolean());
    }

    @Test
    @DisplayName("Cancels the provisioning row when Accounting rejects the reservation")
    void cancelsProvisioningWhenAccountingRejectsTheReservation() {
        AttemptStartRequest request = new AttemptStartRequest(courseId, nodeId, AttemptType.NORMAL);
        AttemptEntity provisioning = buildAttempt(AttemptStatus.PROVISIONING);
        AccountingReservationRejectedException rejected =
                new AccountingReservationRejectedException("INSUFFICIENT_LIVES", null);

        when(transactions.findCurrent(studentId, challengeId, courseId))
                .thenReturn(Optional.of(provisioning));
        when(resumption.resume(provisioning)).thenThrow(rejected);

        assertThatThrownBy(() -> service.start(studentId, TestOrganizations.TEST_ORGANIZATION, challengeId, request))
                .isSameAs(rejected);

        verify(transactions).cancelRefusedProvisioning(attemptId,
                "ACCOUNTING_RESERVATION_REJECTED: INSUFFICIENT_LIVES");
    }

    @Test
    @DisplayName("Cancels the provisioning row on a validated upstream Accounting failure")
    void cancelsProvisioningOnBadGatewayAccountingFailure() {
        AttemptStartRequest request = new AttemptStartRequest(courseId, nodeId, AttemptType.NORMAL);
        AttemptEntity provisioning = buildAttempt(AttemptStatus.PROVISIONING);
        AccountingReservationException failure = new AccountingReservationException(
                "ACCOUNTING_INVALID_RESPONSE", HttpStatus.BAD_GATEWAY, "invalid response");

        when(transactions.findCurrent(studentId, challengeId, courseId))
                .thenReturn(Optional.of(provisioning));
        when(resumption.resume(provisioning)).thenThrow(failure);

        assertThatThrownBy(() -> service.start(studentId, TestOrganizations.TEST_ORGANIZATION, challengeId, request))
                .isSameAs(failure);

        verify(exceptionalClosure).closeProvisioningAsCancelled(attemptId, "ACCOUNTING_INVALID_RESPONSE");
    }

    @Test
    @DisplayName("Keeps the provisioning row when the Accounting failure is retryable")
    void keepsProvisioningOnRetryableAccountingFailure() {
        AttemptStartRequest request = new AttemptStartRequest(courseId, nodeId, AttemptType.NORMAL);
        AttemptEntity provisioning = buildAttempt(AttemptStatus.PROVISIONING);
        AccountingReservationException failure = new AccountingReservationException(
                "ACCOUNTING_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE, "Accounting is down");

        when(transactions.findCurrent(studentId, challengeId, courseId))
                .thenReturn(Optional.of(provisioning));
        when(resumption.resume(provisioning)).thenThrow(failure);

        assertThatThrownBy(() -> service.start(studentId, TestOrganizations.TEST_ORGANIZATION, challengeId, request))
                .isSameAs(failure);

        verify(exceptionalClosure, never()).closeProvisioningAsCancelled(any(), any());
    }

    @Test
    @DisplayName("Returns a retryable pending state while a practical workspace is still provisioning")
    void returnsPendingStateForRetryablePracticalProvisioningFailure() {
        AttemptEntity provisioning = buildAttempt(AttemptStatus.PROVISIONING);
        PracticalAttemptProvisioningException failure = new PracticalAttemptProvisioningException(
                "PRACTICAL_ATTEMPT_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE, "workspace is still provisioning");
        when(transactions.findCurrent(studentId, challengeId, courseId)).thenReturn(Optional.of(provisioning));
        when(resumption.resume(provisioning)).thenThrow(failure);

        AttemptResponse response = service.start(studentId, TestOrganizations.TEST_ORGANIZATION, challengeId,
                new AttemptStartRequest(courseId, nodeId, AttemptType.NORMAL));

        assertThat(response.status()).isEqualTo(AttemptStatus.PROVISIONING);
        assertThat(response.provisioningPhase()).isEqualTo(AttemptProvisioningPhase.PREPARING_WORKSPACE);
        verify(exceptionalClosure, never()).closeProvisioningAsCancelled(any(), any());
    }

    @Test
    @DisplayName("Throws StudentNotEligibleException when ineligible and no concurrent active attempt exists")
    void ineligibilityWithoutConcurrentAttemptThrowsException() {
        AttemptStartRequest request = new AttemptStartRequest(courseId, nodeId, AttemptType.NORMAL);

        when(transactions.findCurrent(studentId, challengeId, courseId))
                .thenReturn(Optional.empty());
        when(operations.checkEligibility(studentId, courseId, nodeId))
                .thenReturn(new AttemptEligibility(false, "LACKS_PREREQUISITES"));
        when(transactions.findActive(TestOrganizations.TEST_ORGANIZATION, studentId, challengeId, courseId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.start(studentId, TestOrganizations.TEST_ORGANIZATION, challengeId, request))
                .isInstanceOf(StudentNotEligibleException.class)
                .hasMessageContaining("LACKS_PREREQUISITES");

        verify(transactions, never()).saveProvisioning(any(AttemptTarget.class),
                any(),
                any(),
                any(),
                anyBoolean());
    }

    @Test
    @DisplayName("Recovers from ineligibility when concurrent race condition created an active attempt")
    void ineligibilityRecoversWhenConcurrentActiveAttemptExists() {
        AttemptStartRequest request = new AttemptStartRequest(courseId, nodeId, AttemptType.NORMAL);
        AttemptEntity concurrent = buildAttempt(AttemptStatus.STARTED);

        when(transactions.findCurrent(studentId, challengeId, courseId))
                .thenReturn(Optional.empty());
        when(operations.checkEligibility(studentId, courseId, nodeId))
                .thenReturn(new AttemptEligibility(false, "LACKS_PREREQUISITES"));
        when(transactions.findActive(TestOrganizations.TEST_ORGANIZATION, studentId, challengeId, courseId)).thenReturn(Optional.of(concurrent));
        when(resumption.resume(concurrent)).thenReturn(concurrent);

        AttemptResponse response = service.start(studentId, TestOrganizations.TEST_ORGANIZATION, challengeId, request);

        assertThat(response.attemptId()).isEqualTo(attemptId);
        assertThat(response.status()).isEqualTo(AttemptStatus.STARTED);
        verify(transactions, never()).saveProvisioning(any(AttemptTarget.class),
                any(),
                any(),
                any(),
                anyBoolean());
    }

    @Test
    @DisplayName("Prepares theoretical content confirmation when content exists remotely and is unconfirmed locally")
    void preparesTheoreticalContentWhenConfirmedRemotely() {
        AttemptStartRequest request = new AttemptStartRequest(courseId, nodeId, AttemptType.NORMAL);
        AttemptEntity created = buildAttempt(AttemptStatus.PROVISIONING);
        AttemptEntity started = buildAttempt(AttemptStatus.STARTED);

        setupEligibleFlow();
        when(transactions.existingChallengeType(challengeId)).thenReturn(Optional.of(ChallengeType.THEORETICAL));
        when(content.isConfirmed(challengeId)).thenReturn(false);
        when(operations.theoreticalContentExists(eq(challengeId), eq(TestOrganizations.TEST_ORGANIZATION)))
                .thenReturn(true);
        when(snapshots.capture(courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(captured());
        when(transactions.saveProvisioning(eq(new AttemptTarget(studentId, challengeId, courseId, nodeId)),
                eq(new AttemptOpeningKind(ChallengeCategory.NORMAL, false)),
                eq(captured()),
                eq(OpeningOverrides.NONE),
                eq(false))).thenReturn(created);
        when(resumption.resume(created)).thenReturn(started);

        AttemptResponse response = service.start(studentId, TestOrganizations.TEST_ORGANIZATION, challengeId, request);

        assertThat(response.status()).isEqualTo(AttemptStatus.STARTED);
        verify(content).recordTheoreticalConfirmation(challengeId);
        verifyNoInteractions(courseAccess);
    }

    @Test
    @DisplayName("Skips theoretical content confirmation when remote content service reports non-existent content")
    void skipsTheoreticalConfirmationWhenRemoteContentDoesNotExist() {
        AttemptStartRequest request = new AttemptStartRequest(courseId, nodeId, AttemptType.NORMAL);
        AttemptEntity created = buildAttempt(AttemptStatus.PROVISIONING);

        setupEligibleFlow();
        when(transactions.existingChallengeType(challengeId)).thenReturn(Optional.of(ChallengeType.THEORETICAL));
        when(content.isConfirmed(challengeId)).thenReturn(false);
        when(operations.theoreticalContentExists(eq(challengeId), eq(TestOrganizations.TEST_ORGANIZATION)))
                .thenReturn(false);
        when(snapshots.capture(courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(captured());
        when(transactions.saveProvisioning(any(AttemptTarget.class),
                any(),
                any(),
                any(),
                anyBoolean())).thenReturn(created);
        when(resumption.resume(created)).thenReturn(created);

        service.start(studentId, TestOrganizations.TEST_ORGANIZATION, challengeId, request);

        verify(content, never()).recordTheoreticalConfirmation(any());
    }

    @Test
    @DisplayName("Prepares practical content confirmation when unconfirmed locally")
    void preparesPracticalContentWhenUnconfirmed() {
        AttemptStartRequest request = new AttemptStartRequest(courseId, nodeId, AttemptType.NORMAL);
        AttemptEntity created = buildAttempt(AttemptStatus.PROVISIONING);

        setupEligibleFlow();
        when(transactions.existingChallengeType(challengeId)).thenReturn(Optional.of(ChallengeType.PRACTICAL));
        when(content.isConfirmed(challengeId)).thenReturn(false);
        when(snapshots.capture(courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(captured());
        when(transactions.saveProvisioning(any(AttemptTarget.class),
                any(),
                any(),
                any(),
                anyBoolean())).thenReturn(created);
        when(resumption.resume(created)).thenReturn(created);

        service.start(studentId, TestOrganizations.TEST_ORGANIZATION, challengeId, request);

        verify(content).confirmPracticalIfAvailable(challengeId);
    }

    @Test
    @DisplayName("Tolerates concurrent confirmation race condition during content preparation")
    void toleratesConcurrentConfirmationRace() {
        AttemptStartRequest request = new AttemptStartRequest(courseId, nodeId, AttemptType.NORMAL);
        AttemptEntity created = buildAttempt(AttemptStatus.PROVISIONING);

        setupEligibleFlow();
        when(transactions.existingChallengeType(challengeId)).thenReturn(Optional.of(ChallengeType.THEORETICAL));
        // First check returns false, during write throws duplicate key, then confirmed returns true
        when(content.isConfirmed(challengeId)).thenReturn(false, true);
        when(operations.theoreticalContentExists(eq(challengeId), eq(TestOrganizations.TEST_ORGANIZATION)))
                .thenReturn(true);
        doThrow(new DataIntegrityViolationException("duplicate confirmation receipt"))
                .when(content).recordTheoreticalConfirmation(challengeId);
        when(snapshots.capture(courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(captured());
        when(transactions.saveProvisioning(any(AttemptTarget.class),
                any(),
                any(),
                any(),
                anyBoolean())).thenReturn(created);
        when(resumption.resume(created)).thenReturn(created);

        AttemptResponse response = service.start(studentId, TestOrganizations.TEST_ORGANIZATION, challengeId, request);

        assertThat(response).isNotNull();
    }

    @Test
    @DisplayName("Recovers from ActiveAttemptExistsException during provisioning when concurrent attempt exists")
    void recoversFromProvisioningConflictWhenConcurrentAttemptExists() {
        AttemptStartRequest request = new AttemptStartRequest(courseId, nodeId, AttemptType.NORMAL);
        AttemptEntity concurrent = buildAttempt(AttemptStatus.STARTED);

        setupEligibleFlow();
        when(transactions.existingChallengeType(challengeId)).thenReturn(Optional.empty());
        when(snapshots.capture(courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(captured());
        when(transactions.saveProvisioning(any(AttemptTarget.class),
                any(),
                any(),
                any(),
                anyBoolean()))
                .thenThrow(new ActiveAttemptExistsException());
        when(transactions.findActive(TestOrganizations.TEST_ORGANIZATION, studentId, challengeId, courseId)).thenReturn(Optional.of(concurrent));
        when(resumption.resume(concurrent)).thenReturn(concurrent);

        AttemptResponse response = service.start(studentId, TestOrganizations.TEST_ORGANIZATION, challengeId, request);

        assertThat(response.attemptId()).isEqualTo(attemptId);
        assertThat(response.status()).isEqualTo(AttemptStatus.STARTED);
    }

    @Test
    @DisplayName("Rethrows ActiveAttemptExistsException when no concurrent active attempt can be found")
    void rethrowsProvisioningConflictWhenNoConcurrentAttemptFound() {
        AttemptStartRequest request = new AttemptStartRequest(courseId, nodeId, AttemptType.NORMAL);

        setupEligibleFlow();
        when(transactions.existingChallengeType(challengeId)).thenReturn(Optional.empty());
        when(snapshots.capture(courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(captured());
        when(transactions.saveProvisioning(any(AttemptTarget.class),
                any(),
                any(),
                any(),
                anyBoolean()))
                .thenThrow(new ActiveAttemptExistsException());
        when(transactions.findActive(TestOrganizations.TEST_ORGANIZATION, studentId, challengeId, courseId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.start(studentId, TestOrganizations.TEST_ORGANIZATION, challengeId, request))
                .isInstanceOf(ActiveAttemptExistsException.class);
    }

    private void setupEligibleFlow() {
        when(transactions.findCurrent(any(), any(), any())).thenReturn(Optional.empty());
        when(operations.checkEligibility(studentId, courseId, nodeId))
                .thenReturn(new AttemptEligibility(true, null));
        when(transactions.requireOpeningRules(studentId, challengeId, courseId, null, AttemptType.NORMAL, OpeningOverrides.NONE, new OpeningRuleContext(captured(), false)))
                .thenReturn(ChallengeCategory.NORMAL);
    }

    @Test
    @DisplayName("Ignores the student-sent mandatory flag and persists the Roadmap gate value")
    void persistsRoadmapGateMandatoryOverStudentSentFlag() {
        AttemptStartRequest request = new AttemptStartRequest(courseId, nodeId, AttemptType.NORMAL, true);
        AttemptEntity created = buildAttempt(AttemptStatus.PROVISIONING);

        when(transactions.findCurrent(any(), any(), any())).thenReturn(Optional.empty());
        when(operations.checkEligibility(studentId, courseId, nodeId))
                .thenReturn(new AttemptEligibility(true, null, false));
        when(transactions.requireOpeningRules(studentId, challengeId, courseId, null, AttemptType.NORMAL,
                new OpeningOverrides(false, NodeCustomParameters.NONE), new OpeningRuleContext(captured(), false)))
                .thenReturn(ChallengeCategory.NORMAL);
        when(transactions.existingChallengeType(challengeId)).thenReturn(Optional.empty());
        when(snapshots.capture(courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(captured());
        when(transactions.saveProvisioning(eq(new AttemptTarget(studentId, challengeId, courseId, nodeId)),
                eq(new AttemptOpeningKind(ChallengeCategory.NORMAL, false)),
                eq(captured()),
                eq(new OpeningOverrides(false, NodeCustomParameters.NONE)),
                eq(false))).thenReturn(created);
        when(resumption.resume(created)).thenReturn(created);

        service.start(studentId, TestOrganizations.TEST_ORGANIZATION, challengeId, request);

        verify(transactions).saveProvisioning(eq(new AttemptTarget(studentId, challengeId, courseId, nodeId)),
                eq(new AttemptOpeningKind(ChallengeCategory.NORMAL, false)),
                eq(captured()),
                eq(new OpeningOverrides(false, NodeCustomParameters.NONE)),
                eq(false));
    }

    @Test
    @DisplayName("Persists the exam flag reported by the Roadmap gate")
    void persistsRoadmapGateExamFlag() {
        AttemptStartRequest request = new AttemptStartRequest(courseId, nodeId, AttemptType.NORMAL);
        AttemptEntity created = buildAttempt(AttemptStatus.PROVISIONING);
        OpeningOverrides overrides = new OpeningOverrides(null, NodeCustomParameters.NONE, true);

        when(transactions.findCurrent(any(), any(), any())).thenReturn(Optional.empty());
        when(operations.checkEligibility(studentId, courseId, nodeId))
                .thenReturn(new AttemptEligibility(true, null, null, AttemptType.NORMAL, true));
        when(transactions.requireOpeningRules(studentId, challengeId, courseId,
                AttemptType.NORMAL, AttemptType.NORMAL, overrides, new OpeningRuleContext(captured(), true))).thenReturn(ChallengeCategory.NORMAL);
        when(transactions.existingChallengeType(challengeId)).thenReturn(Optional.empty());
        when(snapshots.capture(courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(captured());
        when(transactions.saveProvisioning(eq(new AttemptTarget(studentId, challengeId, courseId, nodeId)),
                eq(new AttemptOpeningKind(ChallengeCategory.NORMAL, true)),
                eq(captured()),
                eq(overrides),
                eq(false))).thenReturn(created);
        when(resumption.resume(created)).thenReturn(created);

        service.start(studentId, TestOrganizations.TEST_ORGANIZATION, challengeId, request);

        verify(transactions).saveProvisioning(eq(new AttemptTarget(studentId, challengeId, courseId, nodeId)),
                eq(new AttemptOpeningKind(ChallengeCategory.NORMAL, true)),
                eq(captured()),
                eq(overrides),
                eq(false));
    }

    @Test
    @DisplayName("Passes the Roadmap AI policy and the gate-reported LLM type to the opening")
    void passesRoadmapAiPolicyToOpeningRules() {
        AttemptStartRequest request = new AttemptStartRequest(courseId, nodeId, AttemptType.LLM);
        AttemptEntity created = buildAttempt(AttemptStatus.PROVISIONING);
        OpeningOverrides overrides = new OpeningOverrides(null, NodeCustomParameters.NONE, null, null, false, null,
                AiPolicy.NONE);

        when(transactions.findCurrent(any(), any(), any())).thenReturn(Optional.empty());
        when(operations.checkEligibility(studentId, courseId, nodeId))
                .thenReturn(new AttemptEligibility(true, null, null, AttemptType.LLM,
                        null, null, false, false, null, null, null));
        when(transactions.requireOpeningRules(studentId, challengeId, courseId,
                AttemptType.LLM, AttemptType.LLM, overrides, new OpeningRuleContext(captured(), false)))
                .thenReturn(ChallengeCategory.LLM);
        when(transactions.existingChallengeType(challengeId)).thenReturn(Optional.empty());
        when(snapshots.capture(courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(captured());
        when(transactions.saveProvisioning(eq(new AttemptTarget(studentId, challengeId, courseId, nodeId)),
                eq(new AttemptOpeningKind(ChallengeCategory.LLM, false, true)),
                eq(captured()),
                eq(overrides),
                eq(false))).thenReturn(created);
        when(resumption.resume(created)).thenReturn(created);

        service.start(studentId, TestOrganizations.TEST_ORGANIZATION, challengeId, request);

        verify(transactions).requireOpeningRules(studentId, challengeId, courseId,
                AttemptType.LLM, AttemptType.LLM, overrides, new OpeningRuleContext(captured(), false));
        verify(transactions).saveProvisioning(eq(new AttemptTarget(studentId, challengeId, courseId, nodeId)),
                eq(new AttemptOpeningKind(ChallengeCategory.LLM, false, true)),
                eq(captured()),
                eq(overrides),
                eq(false));
    }

    @Test
    @DisplayName("Persists the attempt type the Roadmap gate reports instead of the requested one")
    void gateReportedAttemptTypeWinsOverTheRequestedOne() {
        AttemptStartRequest request = new AttemptStartRequest(courseId, nodeId, AttemptType.NORMAL);
        AttemptEntity created = buildAttempt(AttemptStatus.PROVISIONING);

        when(transactions.findCurrent(any(), any(), any())).thenReturn(Optional.empty());
        when(operations.checkEligibility(studentId, courseId, nodeId))
                .thenReturn(new AttemptEligibility(true, null, null, AttemptType.LIVES));
        when(transactions.requireOpeningRules(studentId, challengeId, courseId,
                AttemptType.LIVES, AttemptType.NORMAL, OpeningOverrides.NONE, new OpeningRuleContext(captured(), false))).thenReturn(ChallengeCategory.RECOVERY);
        when(transactions.existingChallengeType(challengeId)).thenReturn(Optional.empty());
        when(snapshots.capture(courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(captured());
        when(transactions.saveProvisioning(eq(new AttemptTarget(studentId, challengeId, courseId, nodeId)),
                eq(new AttemptOpeningKind(ChallengeCategory.RECOVERY, false)),
                eq(captured()),
                eq(OpeningOverrides.NONE),
                eq(false))).thenReturn(created);
        when(resumption.resume(created)).thenReturn(created);

        service.start(studentId, TestOrganizations.TEST_ORGANIZATION, challengeId, request);

        verify(transactions).requireOpeningRules(studentId, challengeId, courseId,
                AttemptType.LIVES, AttemptType.NORMAL, OpeningOverrides.NONE, new OpeningRuleContext(captured(), false));
        verify(transactions).saveProvisioning(eq(new AttemptTarget(studentId, challengeId, courseId, nodeId)),
                eq(new AttemptOpeningKind(ChallengeCategory.RECOVERY, false)),
                eq(captured()),
                eq(OpeningOverrides.NONE),
                eq(false));
    }

    @Test
    @DisplayName("Keeps the requested attempt type when the gate reports none and still applies its rules")
    void requestedAttemptTypeIsKeptWhenTheGateReportsNone() {
        AttemptStartRequest request = new AttemptStartRequest(courseId, nodeId, AttemptType.LIVES);
        AttemptEntity created = buildAttempt(AttemptStatus.PROVISIONING);

        when(transactions.findCurrent(any(), any(), any())).thenReturn(Optional.empty());
        when(operations.checkEligibility(studentId, courseId, nodeId))
                .thenReturn(new AttemptEligibility(true, null));
        when(transactions.requireOpeningRules(studentId, challengeId, courseId, null, AttemptType.LIVES, OpeningOverrides.NONE, new OpeningRuleContext(captured(), false)))
                .thenReturn(ChallengeCategory.RECOVERY);
        when(transactions.existingChallengeType(challengeId)).thenReturn(Optional.empty());
        when(snapshots.capture(courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(captured());
        when(transactions.saveProvisioning(eq(new AttemptTarget(studentId, challengeId, courseId, nodeId)),
                eq(new AttemptOpeningKind(ChallengeCategory.RECOVERY, false)),
                eq(captured()),
                eq(OpeningOverrides.NONE),
                eq(false))).thenReturn(created);
        when(resumption.resume(created)).thenReturn(created);

        service.start(studentId, TestOrganizations.TEST_ORGANIZATION, challengeId, request);

        verify(transactions).requireOpeningRules(studentId, challengeId, courseId, null, AttemptType.LIVES,
                OpeningOverrides.NONE, new OpeningRuleContext(captured(), false));
        verify(transactions).saveProvisioning(eq(new AttemptTarget(studentId, challengeId, courseId, nodeId)),
                eq(new AttemptOpeningKind(ChallengeCategory.RECOVERY, false)),
                eq(captured()),
                eq(OpeningOverrides.NONE),
                eq(false));
    }

    @Test
    @DisplayName("Reads the Roadmap node window on every new opening and persists it with the attempt")
    void readsRoadmapWindowForNewOpening() {
        AttemptStartRequest request = new AttemptStartRequest(courseId, nodeId, AttemptType.NORMAL);
        AttemptEntity created = buildAttempt(AttemptStatus.PROVISIONING);
        AttemptAvailabilityWindow window = new AttemptAvailabilityWindow(
                Instant.parse("2026-10-24T00:00:00Z"), Instant.parse("2026-10-31T00:00:00Z"));
        OpeningOverrides overrides = OpeningOverrides.NONE.withWindow(window);

        setupEligibleFlow();
        when(operations.availabilityWindow(courseId, challengeId, nodeId)).thenReturn(window);
        when(transactions.requireOpeningRules(studentId, challengeId, courseId, null, AttemptType.NORMAL, overrides, new OpeningRuleContext(captured(), false)))
                .thenReturn(ChallengeCategory.NORMAL);
        when(transactions.existingChallengeType(challengeId)).thenReturn(Optional.empty());
        when(snapshots.capture(courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(captured());
        when(transactions.saveProvisioning(eq(new AttemptTarget(studentId, challengeId, courseId, nodeId)),
                eq(new AttemptOpeningKind(ChallengeCategory.NORMAL, false)),
                eq(captured()),
                eq(overrides),
                eq(false))).thenReturn(created);
        when(resumption.resume(created)).thenReturn(created);

        service.start(studentId, TestOrganizations.TEST_ORGANIZATION, challengeId, request);

        verify(operations).availabilityWindow(courseId, challengeId, nodeId);
        verify(transactions).saveProvisioning(eq(new AttemptTarget(studentId, challengeId, courseId, nodeId)),
                eq(new AttemptOpeningKind(ChallengeCategory.NORMAL, false)),
                eq(captured()),
                eq(overrides),
                eq(false));
    }

    @Test
    @DisplayName("Refuses the opening when Roadmap cannot report the node window")
    void refusesOpeningWhenWindowIsUnavailable() {
        AttemptStartRequest request = new AttemptStartRequest(courseId, nodeId, AttemptType.NORMAL);

        setupEligibleFlow();
        when(operations.availabilityWindow(courseId, challengeId, nodeId))
                .thenThrow(new RoadmapUnavailableException());

        assertThatThrownBy(() -> service.start(studentId, TestOrganizations.TEST_ORGANIZATION, challengeId, request))
                .isInstanceOf(RoadmapUnavailableException.class);

        verify(transactions, never()).saveProvisioning(any(AttemptTarget.class),
                any(),
                any(),
                any(),
                anyBoolean());
    }

    @Test
    @DisplayName("Answers the gate date restriction with the same conflict as a closed window")
    void mapsGateDateRestrictionToTheWindowConflict() {
        AttemptStartRequest request = new AttemptStartRequest(courseId, nodeId, AttemptType.NORMAL);

        when(transactions.findCurrent(any(), any(), any())).thenReturn(Optional.empty());
        when(operations.checkEligibility(studentId, courseId, nodeId))
                .thenReturn(new AttemptEligibility(false, "date_restricted", null, null, null, null, true));
        when(transactions.findActive(TestOrganizations.TEST_ORGANIZATION, studentId, challengeId, courseId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.start(studentId, TestOrganizations.TEST_ORGANIZATION, challengeId, request))
                .isInstanceOf(AttemptOutsideWindowException.class);

        verify(operations, never()).availabilityWindow(any(), any(), any());
        verify(transactions, never()).saveProvisioning(any(AttemptTarget.class),
                any(),
                any(),
                any(),
                anyBoolean());
    }

    private static RewardSnapshotCapture.CapturedParameters captured() {
        return new RewardSnapshotCapture.CapturedParameters("snapshot-json", 3);
    }

    private AttemptEntity buildAttempt(AttemptStatus status) {
        return AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .courseId(courseId)
                .studentId(studentId)
                .nodeId(nodeId)
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(1)
                .status(status)
                .startedAt(status == AttemptStatus.STARTED ? LocalDateTime.now() : null)
                .expiresAt(null)
                .build();
    }

    @Test
    @DisplayName("Starting without items passes the choice to the insert of the new attempt")
    void startingWithoutItemsPassesTheChoiceToTheInsert() {
        AttemptStartRequest request = new AttemptStartRequest(courseId, nodeId, AttemptType.NORMAL, null, false);
        AttemptEntity created = buildAttempt(AttemptStatus.PROVISIONING);
        created.setItemsDeclined(true);

        setupEligibleFlow();
        when(transactions.existingChallengeType(challengeId)).thenReturn(Optional.empty());
        when(snapshots.capture(courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(captured());
        when(transactions.saveProvisioning(any(AttemptTarget.class), any(), any(), any(), anyBoolean()))
                .thenReturn(created);
        when(resumption.resume(created)).thenReturn(created);

        AttemptResponse response = service.start(studentId, TestOrganizations.TEST_ORGANIZATION, challengeId, request);

        verify(transactions).saveProvisioning(eq(new AttemptTarget(studentId, challengeId, courseId, nodeId)),
                eq(new AttemptOpeningKind(ChallengeCategory.NORMAL, false)), any(), any(), eq(true));
        assertThat(response.reservedItems()).isEmpty();
    }

    @Test
    @DisplayName("The choice is frozen before resuming: the insert happens first, the reservation after")
    void theChoiceIsFrozenBeforeTheReservation() {
        AttemptStartRequest request = new AttemptStartRequest(courseId, nodeId, AttemptType.NORMAL, null, false);
        AttemptEntity created = buildAttempt(AttemptStatus.PROVISIONING);

        setupEligibleFlow();
        when(transactions.existingChallengeType(challengeId)).thenReturn(Optional.empty());
        when(snapshots.capture(courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(captured());
        when(transactions.saveProvisioning(any(AttemptTarget.class), any(), any(), any(), anyBoolean()))
                .thenReturn(created);
        when(resumption.resume(created)).thenReturn(created);

        service.start(studentId, TestOrganizations.TEST_ORGANIZATION, challengeId, request);

        InOrder order = inOrder(transactions, resumption);
        order.verify(transactions).saveProvisioning(any(AttemptTarget.class), any(), any(), any(), eq(true));
        order.verify(resumption).resume(created);
    }

    @Test
    @DisplayName("Without use_items the new attempt keeps the items")
    void withoutUseItemsTheAttemptKeepsTheItems() {
        AttemptStartRequest request = new AttemptStartRequest(courseId, nodeId, AttemptType.NORMAL);
        AttemptEntity created = buildAttempt(AttemptStatus.PROVISIONING);

        setupEligibleFlow();
        when(transactions.existingChallengeType(challengeId)).thenReturn(Optional.empty());
        when(snapshots.capture(courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(captured());
        when(transactions.saveProvisioning(any(AttemptTarget.class), any(), any(), any(), anyBoolean()))
                .thenReturn(created);
        when(resumption.resume(created)).thenReturn(created);

        service.start(studentId, TestOrganizations.TEST_ORGANIZATION, challengeId, request);

        verify(transactions).saveProvisioning(any(AttemptTarget.class), any(), any(), any(), eq(false));
    }

    @Test
    @DisplayName("use_items true keeps the items like an omitted choice")
    void useItemsTrueKeepsTheItems() {
        AttemptStartRequest request = new AttemptStartRequest(courseId, nodeId, AttemptType.NORMAL, null, true);
        AttemptEntity created = buildAttempt(AttemptStatus.PROVISIONING);

        setupEligibleFlow();
        when(transactions.existingChallengeType(challengeId)).thenReturn(Optional.empty());
        when(snapshots.capture(courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(captured());
        when(transactions.saveProvisioning(any(AttemptTarget.class), any(), any(), any(), anyBoolean()))
                .thenReturn(created);
        when(resumption.resume(created)).thenReturn(created);

        service.start(studentId, TestOrganizations.TEST_ORGANIZATION, challengeId, request);

        verify(transactions).saveProvisioning(any(AttemptTarget.class), any(), any(), any(), eq(false));
    }

    @Test
    @DisplayName("Resuming an open attempt never changes its item choice")
    void resumingNeverChangesTheItemChoice() {
        AttemptStartRequest request = new AttemptStartRequest(courseId, nodeId, AttemptType.NORMAL, null, false);
        AttemptEntity existing = buildAttempt(AttemptStatus.STARTED);
        when(transactions.findCurrent(studentId, challengeId, courseId)).thenReturn(Optional.of(existing));
        when(resumption.resume(existing)).thenReturn(existing);

        service.start(studentId, TestOrganizations.TEST_ORGANIZATION, challengeId, request);

        verify(transactions, never()).saveProvisioning(any(AttemptTarget.class), any(), any(), any(), anyBoolean());
        assertThat(existing.getItemsDeclined()).isNotEqualTo(Boolean.TRUE);
    }

    @Test
    @DisplayName("The response lists the items the attempt was opened with")
    void responseListsTheReservedItems() {
        AttemptStartRequest request = new AttemptStartRequest(courseId, nodeId, AttemptType.NORMAL);
        AttemptEntity existing = buildAttempt(AttemptStatus.STARTED);
        UUID shield = UUID.randomUUID();
        existing.setUsedItems(shield.toString());
        existing.setItemEffects("ABSORB_FAILURE");
        when(transactions.findCurrent(studentId, challengeId, courseId)).thenReturn(Optional.of(existing));
        when(resumption.resume(existing)).thenReturn(existing);

        AttemptResponse response = service.start(studentId, TestOrganizations.TEST_ORGANIZATION, challengeId, request);

        assertThat(response.reservedItems()).containsExactly(new ReservedItemResponse(shield, "ABSORB_FAILURE"));
    }

    @Test
    @DisplayName("A student exception replaces only the cohort closing and keeps the cohort opening")
    void studentExceptionReplacesOnlyTheCohortClosing() {
        Instant from = Instant.parse("2026-10-24T00:00:00Z");
        Instant cohortUntil = Instant.parse("2026-10-31T00:00:00Z");
        Instant exceptionUntil = Instant.parse("2026-11-20T23:59:59Z");
        AttemptAvailabilityWindow cohort = new AttemptAvailabilityWindow(from, cohortUntil);
        AttemptEligibility withException = new AttemptEligibility(true, null, null, null, null, null, false,
                null, null, null, exceptionUntil);

        assertThat(AttemptOpeningService.studentWindow(withException, cohort))
                .isEqualTo(new AttemptAvailabilityWindow(from, exceptionUntil));
    }

    @Test
    @DisplayName("Without a student exception the cohort window is used unchanged")
    void withoutStudentExceptionTheCohortWindowIsUnchanged() {
        AttemptAvailabilityWindow cohort = new AttemptAvailabilityWindow(
                Instant.parse("2026-10-24T00:00:00Z"), Instant.parse("2026-10-31T00:00:00Z"));

        assertThat(AttemptOpeningService.studentWindow(new AttemptEligibility(true, null), cohort))
                .isSameAs(cohort);
    }

    @Test
    @DisplayName("A student exception on an unbounded cohort window keeps the opening open")
    void studentExceptionKeepsAnUnboundedOpeningOpen() {
        Instant exceptionUntil = Instant.parse("2026-11-20T23:59:59Z");
        AttemptEligibility withException = new AttemptEligibility(true, null, null, null, null, null, false,
                null, null, null, exceptionUntil);

        assertThat(AttemptOpeningService.studentWindow(withException, AttemptAvailabilityWindow.UNRESTRICTED))
                .isEqualTo(new AttemptAvailabilityWindow(null, exceptionUntil));
    }

    @Test
    @DisplayName("A student exception keeps the cohort opening even when it has not started yet")
    void studentExceptionKeepsACohortOpeningStillInTheFuture() {
        Instant futureFrom = Instant.parse("2099-01-01T00:00:00Z");
        AttemptAvailabilityWindow cohort = new AttemptAvailabilityWindow(
                futureFrom, Instant.parse("2099-02-01T00:00:00Z"));
        Instant exceptionUntil = Instant.parse("2099-03-01T00:00:00Z");
        AttemptEligibility withException = new AttemptEligibility(true, null, null, null, null, null, false,
                null, null, null, exceptionUntil);

        assertThat(AttemptOpeningService.studentWindow(withException, cohort).from()).isEqualTo(futureFrom);
    }
}
