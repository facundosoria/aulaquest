package ar.edu.utn.frc.tup.p4.attempts.service;

import static ar.edu.utn.frc.tup.p4.attempts.fixtures.ReservedItemFixtures.sampleReservation;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.mockito.InOrder;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.integration.AttemptOpeningOperations;
import ar.edu.utn.frc.tup.p4.attempts.integration.AttemptProvisioningContext;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptOpeningTransactions.ProvisioningTerms;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AiPolicy;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptMode;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.model.ItemReservationPolicy;
import ar.edu.utn.frc.tup.p4.shared.error.ActiveAttemptExistsException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptAlreadyClosedException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProblemException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProvisioningException;
import ar.edu.utn.frc.tup.p4.shared.error.TheoreticalAttemptProvisioningException;
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.ReservationOutcome;
import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.ReservedItem;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import java.net.URI;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

/** Unit tests for AttemptResumption verifying the reserve to activate flow with life-hold and items. */
class AttemptResumptionTest {

    private AttemptOpeningTransactions transactions;
    private AttemptOpeningOperations operations;
    private AttemptExceptionalClosure closure;
    private AttemptResumption resumption;

    @BeforeEach
    void setUp() {
        transactions = mock(AttemptOpeningTransactions.class);
        operations = mock(AttemptOpeningOperations.class);
        closure = mock(AttemptExceptionalClosure.class);
        resumption = new AttemptResumption(transactions, operations, closure);
        when(transactions.freezeTutor(any(), anyBoolean()))
                .thenAnswer(invocation -> invocation.getArgument(1));
        when(transactions.provisioningTerms(any()))
                .thenReturn(new ProvisioningTerms(null, false, ItemReservationPolicy.unrestricted(), null));
    }

    @Test
    void resumePracticalAttemptSendsTheFrozenAiPolicyAndTheAttemptMode() {
        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        AttemptEntity provisioningAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.PROVISIONING)
                .build();
        AttemptEntity startedAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .status(AttemptStatus.STARTED)
                .build();
        when(transactions.challengeType(challengeId)).thenReturn(ChallengeType.PRACTICAL);
        when(transactions.provisioningTerms(provisioningAttempt))
                .thenReturn(new ProvisioningTerms(null, false, ItemReservationPolicy.unrestricted(), null, true));
        when(transactions.freezeAiPolicy(attemptId, false)).thenReturn(AiPolicy.SOCRATIC_TUTOR);
        when(operations.reserve(any(AttemptProvisioningContext.class)))
                .thenReturn(new ReservationOutcome(null, List.of()));
        when(transactions.activate(eq(attemptId), eq(ChallengeType.PRACTICAL), any(), any()))
                .thenReturn(startedAttempt);

        resumption.resume(provisioningAttempt);

        ArgumentCaptor<AttemptProvisioningContext> context = ArgumentCaptor.forClass(AttemptProvisioningContext.class);
        verify(operations).provision(context.capture());
        assertThat(context.getValue().aiPolicy()).isEqualTo(AiPolicy.SOCRATIC_TUTOR);
        assertThat(context.getValue().attemptMode()).isEqualTo(AttemptMode.ASSESSMENT);
    }

    @Test
    void resumeProvisioningAttemptPropagatesReservedItemsAndEffectsToActivate() {
        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID item1 = UUID.randomUUID();
        UUID item2 = UUID.randomUUID();

        AttemptEntity provisioningAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .studentId(studentId)
                .courseId(courseId)
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.PROVISIONING)
                .build();

        List<ReservedItem> reservedItems = List.of(
                sampleReservation(item1, "BOOST_XP"),
                sampleReservation(item2, "ABSORB_FAILURE")
        );
        ReservationOutcome outcome = new ReservationOutcome("hold-123", reservedItems);

        AttemptEntity startedAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .status(AttemptStatus.STARTED)
                .usedItems(item1 + "," + item2)
                .itemEffects("BOOST_XP,ABSORB_FAILURE")
                .lifeHoldId("hold-123")
                .build();

        when(transactions.challengeType(challengeId)).thenReturn(ChallengeType.PRACTICAL);
        when(transactions.provisioningTerms(provisioningAttempt))
                .thenReturn(new ProvisioningTerms(null, true, ItemReservationPolicy.unrestricted(), null, true));
        when(operations.reserve(any(AttemptProvisioningContext.class))).thenReturn(outcome);
        when(transactions.activate(eq(attemptId), eq(ChallengeType.PRACTICAL), eq(reservedItems), eq("hold-123")))
                .thenReturn(startedAttempt);

        AttemptEntity result = resumption.resume(provisioningAttempt);

        assertThat(result).isSameAs(startedAttempt);
        assertThat(result.getStatus()).isEqualTo(AttemptStatus.STARTED);
        assertThat(result.getItemEffects()).isEqualTo("BOOST_XP,ABSORB_FAILURE");
        assertThat(result.getLifeHoldId()).isEqualTo("hold-123");

        ArgumentCaptor<AttemptProvisioningContext> context = ArgumentCaptor.forClass(AttemptProvisioningContext.class);
        verify(operations).reserve(context.capture());
        verify(operations).provision(context.capture());
        assertThat(context.getAllValues()).allSatisfy(value -> assertThat(value.isExam()).isTrue());
        verify(transactions).activate(attemptId, ChallengeType.PRACTICAL, reservedItems, "hold-123");
    }

    @Test
    void resumeMapsAnAttemptClosedDuringActivationToTheClosedAttemptConflict() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity provisioningAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(UUID.randomUUID())
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.PROVISIONING)
                .build();
        AttemptEntity cancelled = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .status(AttemptStatus.FAILED)
                .closureReason("CANCELLED")
                .build();

        when(transactions.challengeType(provisioningAttempt.getChallengeId())).thenReturn(ChallengeType.THEORETICAL);
        when(transactions.provisioningTerms(provisioningAttempt))
                .thenReturn(new ProvisioningTerms(null, false, ItemReservationPolicy.unrestricted(), null));
        when(operations.reserve(any(AttemptProvisioningContext.class)))
                .thenReturn(new ReservationOutcome(null, List.of()));
        when(transactions.activate(eq(attemptId), eq(ChallengeType.THEORETICAL), any(), any()))
                .thenReturn(cancelled);

        assertThatThrownBy(() -> resumption.resume(provisioningAttempt))
                .isInstanceOf(AttemptAlreadyClosedException.class)
                .hasMessageContaining(attemptId.toString())
                .hasMessageContaining("FAILED");
    }

    @Test
    void resumeAlreadyStartedAttemptReturnsDirectlyWithoutReReserving() {
        AttemptEntity startedAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .status(AttemptStatus.STARTED)
                .build();

        AttemptEntity result = resumption.resume(startedAttempt);

        assertThat(result).isSameAs(startedAttempt);
        verify(operations, never()).reserve(any());
        verify(transactions, never()).activate(any(), any(), any(), any());
    }

    @Test
    void resumeAttemptWithInvalidStatusThrowsActiveAttemptExistsException() {
        AttemptEntity submittedAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED)
                .build();

        assertThatThrownBy(() -> resumption.resume(submittedAttempt))
                .isInstanceOf(ActiveAttemptExistsException.class);
    }

    @Test
    void resumeProvisioningAttemptPassesDeadlineFromTransactions() {
        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        Instant deadline = Instant.parse("2026-10-15T20:00:00Z");

        AttemptEntity provisioningAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .studentId(studentId)
                .courseId(courseId)
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.PROVISIONING)
                .build();

        ReservationOutcome outcome = new ReservationOutcome(null, List.of());

        when(transactions.challengeType(challengeId)).thenReturn(ChallengeType.PRACTICAL);
        when(transactions.provisioningTerms(provisioningAttempt))
                .thenReturn(new ProvisioningTerms(deadline, false, ItemReservationPolicy.unrestricted(), null));
        when(operations.reserve(any(AttemptProvisioningContext.class))).thenReturn(outcome);
        when(transactions.activate(any(), any(), any(), any())).thenReturn(
                AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(attemptId).status(AttemptStatus.STARTED).build());

        resumption.resume(provisioningAttempt);

        org.mockito.ArgumentCaptor<AttemptProvisioningContext> captor =
                org.mockito.ArgumentCaptor.forClass(AttemptProvisioningContext.class);
        verify(operations).provision(captor.capture());
        assertThat(captor.getValue().deadline()).isEqualTo(deadline);
    }

    @Test
    void resumeProvisioningAttemptWithPersistedExpiresAtReusesSameDeadline() {
        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        LocalDateTime expiresAt = LocalDateTime.of(2026, 10, 15, 18, 0);
        Instant deadline = Instant.parse("2026-10-15T21:00:00Z");

        AttemptEntity provisioningAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .studentId(studentId)
                .courseId(courseId)
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.PROVISIONING)
                .expiresAt(expiresAt)
                .build();

        ReservationOutcome outcome = new ReservationOutcome(null, List.of());

        when(transactions.challengeType(challengeId)).thenReturn(ChallengeType.PRACTICAL);
        when(transactions.provisioningTerms(provisioningAttempt))
                .thenReturn(new ProvisioningTerms(deadline, false, ItemReservationPolicy.unrestricted(), null));
        when(operations.reserve(any(AttemptProvisioningContext.class))).thenReturn(outcome);
        when(transactions.activate(any(), any(), any(), any())).thenReturn(
                AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(attemptId).status(AttemptStatus.STARTED).build());

        resumption.resume(provisioningAttempt);

        org.mockito.ArgumentCaptor<AttemptProvisioningContext> captor =
                org.mockito.ArgumentCaptor.forClass(AttemptProvisioningContext.class);
        verify(operations).provision(captor.capture());
        assertThat(captor.getValue().deadline()).isEqualTo(deadline);
        verify(transactions).provisioningTerms(provisioningAttempt);
    }

    @Test
    void resumeRecoveryAttemptUsesThePinnedTermsAndStakesNothing() {
        AttemptEntity recovery = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .challengeId(UUID.randomUUID())
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .category(ChallengeCategory.RECOVERY)
                .status(AttemptStatus.PROVISIONING)
                .build();
        Instant deadline = Instant.parse("2026-10-16T12:00:00Z");
        when(transactions.challengeType(recovery.getChallengeId())).thenReturn(ChallengeType.THEORETICAL);
        when(transactions.provisioningTerms(recovery)).thenReturn(new ProvisioningTerms(
                deadline, false, ItemReservationPolicy.unrestricted(), null, null, true));
        when(transactions.activate(any(), any(), any(), any())).thenReturn(
                AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(recovery.getId()).status(AttemptStatus.STARTED).build());

        resumption.resume(recovery);

        ArgumentCaptor<AttemptProvisioningContext> captor = ArgumentCaptor.forClass(AttemptProvisioningContext.class);
        verify(operations).provision(captor.capture());
        assertThat(captor.getValue().deadline()).isEqualTo(deadline);
        assertThat(captor.getValue().lifeAtStake()).isFalse();
        assertThat(captor.getValue().itemReservationPolicy()).isEqualTo(ItemReservationPolicy.unrestricted());
        assertThat(captor.getValue().llmAllowed()).isTrue();
        verify(operations, never()).reserve(any());
    }

    @Test
    void resumeRecoveryAttemptSendsThePersistedPublicationId() {
        String publicationId = "publication-" + UUID.randomUUID();
        AttemptEntity recovery = AttemptEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(UUID.randomUUID())
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .category(ChallengeCategory.RECOVERY)
                .status(AttemptStatus.PROVISIONING)
                .publicationId(publicationId)
                .build();
        when(transactions.challengeType(recovery.getChallengeId())).thenReturn(ChallengeType.PRACTICAL);
        when(transactions.activate(any(), any(), any(), any())).thenReturn(
                AttemptEntity.builder().id(recovery.getId()).status(AttemptStatus.STARTED).build());

        resumption.resume(recovery);

        ArgumentCaptor<AttemptProvisioningContext> captor = ArgumentCaptor.forClass(AttemptProvisioningContext.class);
        verify(operations).provision(captor.capture());
        assertThat(captor.getValue().publicationId()).isEqualTo(publicationId);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void resumeProvisioningAttemptCarriesThePinnedLlmAllowed(boolean llmAllowed) {
        AttemptEntity attempt = AttemptEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(UUID.randomUUID())
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.PROVISIONING)
                .build();
        when(transactions.challengeType(attempt.getChallengeId())).thenReturn(ChallengeType.PRACTICAL);
        when(transactions.provisioningTerms(attempt)).thenReturn(new ProvisioningTerms(
                null, false, ItemReservationPolicy.unrestricted(), null, null, llmAllowed));
        when(operations.reserve(any())).thenReturn(new ReservationOutcome(null, List.of()));
        when(transactions.activate(any(), any(), any(), any())).thenReturn(
                AttemptEntity.builder().id(attempt.getId()).status(AttemptStatus.STARTED).build());

        resumption.resume(attempt);

        ArgumentCaptor<AttemptProvisioningContext> captor = ArgumentCaptor.forClass(AttemptProvisioningContext.class);
        verify(operations).provision(captor.capture());
        assertThat(captor.getValue().llmAllowed()).isEqualTo(llmAllowed);
    }

    @Test
    void resumePassesPinnedItemPolicyToReservation() {
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .challengeId(UUID.randomUUID())
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.PROVISIONING)
                .build();
        ItemReservationPolicy policy = new ItemReservationPolicy(true, List.of("ABSORB_FAILURE"), 1);
        when(transactions.challengeType(attempt.getChallengeId())).thenReturn(ChallengeType.THEORETICAL);
        when(transactions.provisioningTerms(attempt)).thenReturn(new ProvisioningTerms(null, false, policy, null));
        when(operations.reserve(any())).thenReturn(new ReservationOutcome(null, List.of()));
        when(transactions.activate(any(), any(), any(), any())).thenReturn(
                AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(attempt.getId()).status(AttemptStatus.STARTED).build());

        resumption.resume(attempt);

        ArgumentCaptor<AttemptProvisioningContext> captor = ArgumentCaptor.forClass(AttemptProvisioningContext.class);
        verify(operations).reserve(captor.capture());
        assertThat(captor.getValue().itemReservationPolicy()).isEqualTo(policy);
    }

    @Test
    void resumeClosesTheAttemptWhenProvisioningFailsDefinitively() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity provisioningAttempt = AttemptEntity.builder()
                .id(attemptId)
                .challengeId(UUID.randomUUID())
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.PROVISIONING)
                .build();
        when(transactions.challengeType(provisioningAttempt.getChallengeId()))
                .thenReturn(ChallengeType.PRACTICAL);
        when(operations.reserve(any())).thenReturn(new ReservationOutcome(null, List.of()));
        // The terminal failure answers the contract 503 of a cancelled workspace; the
        // terminal flag, not the status, is what decides the cancellation.
        doThrow(new PracticalAttemptProvisioningException(
                "PRACTICAL_WORKSPACE_FAILED", HttpStatus.SERVICE_UNAVAILABLE, "start a new attempt", null, true))
                .when(operations).provision(any());

        assertThatThrownBy(() -> resumption.resume(provisioningAttempt))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class,
                        failure -> assertThat(failure.closesProvisioning()).isTrue());

        verify(transactions).recordReservation(attemptId, List.of(), null);
        verify(transactions).recordPracticalWorkspaceFailure(attemptId, "PRACTICAL_WORKSPACE_FAILED", null);
        verify(closure).closeProvisioningAsCancelled(attemptId, "PRACTICAL_WORKSPACE_FAILED");
        verify(transactions, never()).activate(any(), any(), any(), any());
    }

    @Test
    void resumeClosesATheoreticalAttemptTheAudienceRefusesSoTheLifeIsReleased() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity provisioningAttempt = AttemptEntity.builder()
                .id(attemptId)
                .challengeId(UUID.randomUUID())
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.PROVISIONING)
                .build();
        when(transactions.challengeType(provisioningAttempt.getChallengeId()))
                .thenReturn(ChallengeType.THEORETICAL);
        when(operations.reserve(any())).thenReturn(new ReservationOutcome(null, List.of()));
        doThrow(new TheoreticalAttemptProvisioningException(
                TheoreticalAttemptProvisioningException.NOT_AVAILABLE_FOR_STUDENT, HttpStatus.FORBIDDEN,
                "not available"))
                .when(operations).provision(any());

        assertThatThrownBy(() -> resumption.resume(provisioningAttempt))
                .isInstanceOfSatisfying(TheoreticalAttemptProvisioningException.class,
                        failure -> assertThat(failure.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));

        verify(closure).closeProvisioningAsCancelled(attemptId,
                TheoreticalAttemptProvisioningException.NOT_AVAILABLE_FOR_STUDENT);
        verify(transactions, never()).activate(any(), any(), any(), any());
    }

    @Test
    void resumeKeepsATheoreticalAttemptPendingWhenTema04IsUnavailable() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity provisioningAttempt = AttemptEntity.builder()
                .id(attemptId)
                .challengeId(UUID.randomUUID())
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.PROVISIONING)
                .build();
        when(transactions.challengeType(provisioningAttempt.getChallengeId()))
                .thenReturn(ChallengeType.THEORETICAL);
        when(operations.reserve(any())).thenReturn(new ReservationOutcome(null, List.of()));
        doThrow(new TheoreticalAttemptProvisioningException(
                "THEORETICAL_ATTEMPT_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE, "unavailable"))
                .when(operations).provision(any());

        assertThatThrownBy(() -> resumption.resume(provisioningAttempt))
                .isInstanceOf(TheoreticalAttemptProvisioningException.class);

        verify(closure, never()).closeProvisioningAsCancelled(any(), any());
    }

    @Test
    void resumeClosesATheoreticalAttemptTema04RejectsSoTheLifeIsReleased() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity provisioningAttempt = AttemptEntity.builder()
                .id(attemptId)
                .challengeId(UUID.randomUUID())
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.PROVISIONING)
                .build();
        when(transactions.challengeType(provisioningAttempt.getChallengeId()))
                .thenReturn(ChallengeType.THEORETICAL);
        when(operations.reserve(any())).thenReturn(new ReservationOutcome(null, List.of()));
        doThrow(new TheoreticalAttemptProvisioningException(
                TheoreticalAttemptProvisioningException.REJECTED, HttpStatus.BAD_GATEWAY, "rejected"))
                .when(operations).provision(any());

        assertThatThrownBy(() -> resumption.resume(provisioningAttempt))
                .isInstanceOfSatisfying(TheoreticalAttemptProvisioningException.class,
                        failure -> assertThat(failure.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY));

        verify(closure).closeProvisioningAsCancelled(attemptId, TheoreticalAttemptProvisioningException.REJECTED);
        verify(transactions, never()).activate(any(), any(), any(), any());
    }

    @Test
    void resumeDefinitiveFailurePersistsReservationResourcesBeforeCancelling() {
        UUID attemptId = UUID.randomUUID();
        UUID item1 = UUID.randomUUID();
        AttemptEntity provisioningAttempt = AttemptEntity.builder()
                .id(attemptId)
                .challengeId(UUID.randomUUID())
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.PROVISIONING)
                .build();
        List<ReservedItem> items = List.of(sampleReservation(item1, "BOOST_XP"));
        ReservationOutcome reservation = new ReservationOutcome("hold-789", items);

        when(transactions.challengeType(provisioningAttempt.getChallengeId()))
                .thenReturn(ChallengeType.PRACTICAL);
        when(operations.reserve(any())).thenReturn(reservation);
        doThrow(new PracticalAttemptProvisioningException(
                "PRACTICAL_WORKSPACE_FAILED", HttpStatus.SERVICE_UNAVAILABLE, "start a new attempt", null, true))
                .when(operations).provision(any());

        assertThatThrownBy(() -> resumption.resume(provisioningAttempt))
                .isInstanceOf(PracticalAttemptProvisioningException.class);

        InOrder inOrder = inOrder(transactions, operations, closure);
        inOrder.verify(operations).reserve(any());
        inOrder.verify(transactions).recordReservation(attemptId, items, "hold-789");
        inOrder.verify(operations).provision(any());
        inOrder.verify(transactions).recordPracticalWorkspaceFailure(attemptId, "PRACTICAL_WORKSPACE_FAILED", null);
        inOrder.verify(closure).closeProvisioningAsCancelled(attemptId, "PRACTICAL_WORKSPACE_FAILED");
    }

    @Test
    void resumeClosesTheAttemptWhenTheCreationIsRejectedByAValidatedProblem() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity provisioningAttempt = AttemptEntity.builder()
                .id(attemptId)
                .challengeId(UUID.randomUUID())
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.PROVISIONING)
                .build();
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.UNPROCESSABLE_ENTITY, "The challenge template has not been saved yet");
        problem.setType(URI.create("https://tpi.utn.frc/errors/challenge-template-not-ready"));
        problem.setProperty("code", "PRACTICAL_TEMPLATE_NOT_READY");
        when(transactions.challengeType(provisioningAttempt.getChallengeId()))
                .thenReturn(ChallengeType.PRACTICAL);
        when(operations.reserve(any())).thenReturn(new ReservationOutcome(null, List.of()));
        doThrow(new PracticalAttemptProblemException(HttpStatus.BAD_GATEWAY, problem, null, null))
                .when(operations).provision(any());

        assertThatThrownBy(() -> resumption.resume(provisioningAttempt))
                .isInstanceOf(PracticalAttemptProblemException.class);

        // The validated upstream code is what gets persisted and what the closure reports.
        verify(transactions).recordPracticalWorkspaceFailure(attemptId, "PRACTICAL_TEMPLATE_NOT_READY", 422);
        verify(closure).closeProvisioningAsCancelled(attemptId, "PRACTICAL_TEMPLATE_NOT_READY");
        verify(transactions, never()).activate(any(), any(), any(), any());
    }

    @Test
    void resumeClosesTheAttemptOnAPermanentRejectionWithoutAProblem() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity provisioningAttempt = AttemptEntity.builder()
                .id(attemptId)
                .challengeId(UUID.randomUUID())
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.PROVISIONING)
                .build();
        when(transactions.challengeType(provisioningAttempt.getChallengeId()))
                .thenReturn(ChallengeType.PRACTICAL);
        when(operations.reserve(any())).thenReturn(new ReservationOutcome(null, List.of()));
        doThrow(new PracticalAttemptProvisioningException(
                "PRACTICAL_ATTEMPT_REJECTED", HttpStatus.BAD_GATEWAY, "Tema 05 rejected the request (HTTP 422)"))
                .when(operations).provision(any());

        assertThatThrownBy(() -> resumption.resume(provisioningAttempt))
                .isInstanceOf(PracticalAttemptProvisioningException.class);

        verify(transactions).recordPracticalWorkspaceFailure(attemptId, "PRACTICAL_ATTEMPT_REJECTED", null);
        verify(closure).closeProvisioningAsCancelled(attemptId, "PRACTICAL_ATTEMPT_REJECTED");
        verify(transactions, never()).activate(any(), any(), any(), any());
    }

    @Test
    void resumeKeepsTheAttemptWhenTheResponseIsValidatedButInvalid() {
        // A 201 whose body does not match the request (or a status the engine does not
        // know yet) does not prove the identity is rejected: Practical may have created
        // the workspace already, and a new attempt would orphan it. Tema 05 has not
        // agreed on this case yet, so the same identity stays pending and is retried.
        UUID attemptId = UUID.randomUUID();
        AttemptEntity provisioningAttempt = AttemptEntity.builder()
                .id(attemptId)
                .challengeId(UUID.randomUUID())
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.PROVISIONING)
                .build();
        when(transactions.challengeType(provisioningAttempt.getChallengeId()))
                .thenReturn(ChallengeType.PRACTICAL);
        when(operations.reserve(any())).thenReturn(new ReservationOutcome(null, List.of()));
        doThrow(new PracticalAttemptProvisioningException(
                "PRACTICAL_ATTEMPT_INVALID_RESPONSE", HttpStatus.BAD_GATEWAY,
                "Tema 05 returned an invalid or non-started attempt response"))
                .when(operations).provision(any());

        assertThatThrownBy(() -> resumption.resume(provisioningAttempt))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class,
                        failure -> assertThat(failure.closesProvisioning()).isFalse());

        verify(transactions).recordPracticalWorkspaceFailure(attemptId, "PRACTICAL_ATTEMPT_INVALID_RESPONSE", null);
        verify(closure, never()).closeProvisioningAsCancelled(any(), any());
        verify(transactions, never()).activate(any(), any(), any(), any());
    }

    @Test
    void resumeCancelsAndReleasesTheHoldWhenTheProviderIsUnavailable() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity provisioningAttempt = AttemptEntity.builder()
                .id(attemptId)
                .challengeId(UUID.randomUUID())
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.PROVISIONING)
                .build();
        when(transactions.challengeType(provisioningAttempt.getChallengeId()))
                .thenReturn(ChallengeType.PRACTICAL);
        when(operations.reserve(any())).thenReturn(new ReservationOutcome(null, List.of()));
        doThrow(new PracticalAttemptProvisioningException(
                "PRACTICAL_ATTEMPT_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE, "still pending"))
                .when(operations).provision(any());

        assertThatThrownBy(() -> resumption.resume(provisioningAttempt))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class,
                        failure -> assertThat(failure.getCode()).isEqualTo("PRACTICAL_ATTEMPT_UNAVAILABLE"));

        verify(transactions).recordPracticalWorkspaceFailure(attemptId, "PRACTICAL_ATTEMPT_UNAVAILABLE", null);
        verify(closure).closeProvisioningAsCancelled(attemptId, "PRACTICAL_ATTEMPT_UNAVAILABLE");
    }

    @Test
    void resumeKeepsTheAttemptWhenProvisioningFailsWithAnotherRetryableCode() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity provisioningAttempt = AttemptEntity.builder()
                .id(attemptId)
                .challengeId(UUID.randomUUID())
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.PROVISIONING)
                .build();
        when(transactions.challengeType(provisioningAttempt.getChallengeId()))
                .thenReturn(ChallengeType.PRACTICAL);
        when(operations.reserve(any())).thenReturn(new ReservationOutcome(null, List.of()));
        doThrow(new PracticalAttemptProvisioningException(
                "PRACTICAL_ATTEMPT_CONFLICT", HttpStatus.CONFLICT, "still pending"))
                .when(operations).provision(any());

        assertThatThrownBy(() -> resumption.resume(provisioningAttempt))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class,
                        failure -> assertThat(failure.closesProvisioning()).isFalse());

        verify(transactions).recordPracticalWorkspaceFailure(attemptId, "PRACTICAL_ATTEMPT_CONFLICT", null);
        verify(closure, never()).closeProvisioningAsCancelled(any(), any());
    }

    @Test
    void resumePracticalAttemptUsesPreviouslyFrozenTutorWhenCourseAiChanges() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(UUID.randomUUID())
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.PROVISIONING)
                .tutorEnabled(true)
                .build();
        when(transactions.challengeType(attempt.getChallengeId())).thenReturn(ChallengeType.PRACTICAL);
        when(transactions.provisioningTerms(attempt)).thenReturn(new ProvisioningTerms(
                null, false, ItemReservationPolicy.unrestricted(), null, false, false));
        when(transactions.freezeTutor(attemptId, false)).thenReturn(true);
        when(operations.reserve(any())).thenReturn(new ReservationOutcome(null, List.of()));
        when(transactions.activate(any(), any(), any(), any())).thenReturn(
                AttemptEntity.builder().id(attemptId).status(AttemptStatus.STARTED).tutorEnabled(true).build());

        resumption.resume(attempt);

        ArgumentCaptor<AttemptProvisioningContext> captor = ArgumentCaptor.forClass(AttemptProvisioningContext.class);
        verify(operations).provision(captor.capture());
        assertThat(captor.getValue().llmAllowed()).isTrue();
    }

    @Test
    void resumeTheoreticalAndRecoveryAttemptsNeverFreezeTutor() {
        AttemptEntity theoretical = AttemptEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .challengeId(UUID.randomUUID())
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.PROVISIONING)
                .build();
        AttemptEntity recovery = AttemptEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .challengeId(UUID.randomUUID())
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .category(ChallengeCategory.RECOVERY)
                .status(AttemptStatus.PROVISIONING)
                .build();
        when(transactions.challengeType(theoretical.getChallengeId())).thenReturn(ChallengeType.THEORETICAL);
        when(transactions.challengeType(recovery.getChallengeId())).thenReturn(ChallengeType.PRACTICAL);
        when(operations.reserve(any())).thenReturn(new ReservationOutcome(null, List.of()));
        when(transactions.activate(any(), any(), any(), any())).thenReturn(
                AttemptEntity.builder().status(AttemptStatus.STARTED).build());

        resumption.resume(theoretical);
        resumption.resume(recovery);

        verify(transactions, never()).freezeTutor(any(), anyBoolean());
        verify(closure, never()).closeProvisioningAsCancelled(any(), any());
    }
}
