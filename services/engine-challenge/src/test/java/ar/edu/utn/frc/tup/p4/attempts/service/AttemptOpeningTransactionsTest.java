package ar.edu.utn.frc.tup.p4.attempts.service;

import static ar.edu.utn.frc.tup.p4.attempts.fixtures.ReservedItemFixtures.sampleReservation;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptAlreadyClosedException;
import ar.edu.utn.frc.tup.p4.attempts.AttemptParameterFixtures;
import ar.edu.utn.frc.tup.p4.attempts.model.AttemptAvailabilityWindow;
import ar.edu.utn.frc.tup.p4.attempts.model.AttemptOpeningKind;
import ar.edu.utn.frc.tup.p4.attempts.model.AttemptTarget;
import ar.edu.utn.frc.tup.p4.attempts.model.NodeCustomParameters;
import ar.edu.utn.frc.tup.p4.attempts.model.OpeningOverrides;
import ar.edu.utn.frc.tup.p4.challenges.service.PublicationRevisionGate;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptType;
import ar.edu.utn.frc.tup.p4.shared.error.ActiveAttemptExistsException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptOutsideWindowException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptsExhaustedException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeVersionNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeVersionUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProvisioningException;
import ar.edu.utn.frc.tup.p4.shared.error.TheoreticalAttemptProvisioningException;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import org.junit.jupiter.api.DisplayName;
import org.springframework.dao.DataIntegrityViolationException;
import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.challenges.service.ContentConfirmation;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AiPolicy;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.TimeLimitAction;
import ar.edu.utn.frc.tup.p4.shared.domain.model.ItemReservationPolicy;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAiClient;
import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.ReservedItem;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.attempts.model.ReservedItemSnapshot;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLifeDepletionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLifeDepletionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengePublicationRevisionEntity;

/** Unit tests for AttemptOpeningTransactions verifying item and effect persistence. */
class AttemptOpeningTransactionsTest {
    private ChallengeRepository challengeRepository;
    private AcademicVersions academicVersions;
    private AttemptRepository attemptRepository;
    private ContentConfirmation contentConfirmation;
    private AttemptExpirationScheduler expirationScheduler;
    private AttemptOpeningRules attemptOpeningRules;
    private AttemptExceptionalClosure exceptionalClosure;
    private AttemptClosureOutbox statusEvents;
    private PlatformTransactionManager txManager;
    private CourseAiClient courseAiClient;
    private AttemptLifeDepletionRepository lifeDepletions;
    private AttemptOpeningTransactions transactions;

    @BeforeEach
    void setUp() {
        challengeRepository = mock(ChallengeRepository.class);
        academicVersions = mock(AcademicVersions.class);
        attemptRepository = mock(AttemptRepository.class);
        contentConfirmation = mock(ContentConfirmation.class);
        expirationScheduler = mock(AttemptExpirationScheduler.class);
        attemptOpeningRules = mock(AttemptOpeningRules.class);
        exceptionalClosure = mock(AttemptExceptionalClosure.class);
        statusEvents = mock(AttemptClosureOutbox.class);
        txManager = mock(PlatformTransactionManager.class);
        courseAiClient = mock(CourseAiClient.class);
        lifeDepletions = mock(AttemptLifeDepletionRepository.class);
        when(courseAiClient.isAiEnabled(any(), any())).thenReturn(true);
        when(txManager.getTransaction(any())).thenReturn(mock(TransactionStatus.class));

        transactions = new AttemptOpeningTransactions(
                challengeRepository,
                academicVersions,
                attemptRepository,
                contentConfirmation,
                expirationScheduler,
                attemptOpeningRules,
                txManager
        );
        transactions.setCourseAiClient(courseAiClient);
        transactions.setExceptionalClosure(exceptionalClosure);
        transactions.setStatusEvents(statusEvents);
        transactions.setPublicationRevisionGate(usableGate());
        transactions.setPenaltySources(mock(XpPenaltySourceRecorder.class));
        transactions.setLifeDepletions(lifeDepletions);
    }

    private static PublicationRevisionGate usableGate() {
        PublicationRevisionGate gate = mock(PublicationRevisionGate.class);
        when(gate.isPublicationUsable(any())).thenReturn(true);
        return gate;
    }

    @Test
    void aLateReservationCannotModifyATerminalAttempt() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity closed = AttemptEntity.builder().id(attemptId).status(AttemptStatus.FAILED).build();
        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(closed));
        assertThatThrownBy(() -> transactions.recordReservation(attemptId, List.of(), "late-hold"))
                .isInstanceOf(AttemptAlreadyClosedException.class);
        assertThat(closed.getLifeHoldId()).isNull();
        assertThat(closed.getReservationConfirmedAt()).isNull();
    }

    @Test
    void recordReservationPersistsItemsEffectsAndLifeHold() {
        UUID attemptId = UUID.randomUUID();
        UUID item1 = UUID.randomUUID();
        AttemptEntity entity = AttemptEntity.builder().id(attemptId).status(AttemptStatus.PROVISIONING).build();
        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(entity));
        when(attemptRepository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        AttemptEntity updated = transactions.recordReservation(attemptId,
                List.of(sampleReservation(item1, "BOOST_XP")), "hold-123");

        assertThat(updated.getLifeHoldId()).isEqualTo("hold-123");
        assertThat(updated.getUsedItems()).isEqualTo(item1.toString());
        assertThat(updated.getItemEffects()).isEqualTo("BOOST_XP");
        assertThat(updated.getReservationConfirmedAt()).isNotNull();
        verify(attemptRepository).saveAndFlush(entity);
    }

    @Test
    void activationRechecksProvisioningTimeoutAfterAcquiringTheLock() {
        Instant beforeLock = Instant.parse("2026-10-18T12:00:00Z");
        LocalDateTime createdAt = LocalDateTime.ofInstant(beforeLock.minusSeconds(119), ZoneOffset.UTC);
        UUID attemptId = UUID.randomUUID();
        AttemptEntity pending = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(attemptId).status(AttemptStatus.PROVISIONING)
                .countsTowardBudget(false).createdAt(createdAt)
                .reservationConfirmedAt(createdAt).provisioningRequestedAt(createdAt).build();
        transactions.setClock(Clock.fixed(beforeLock, ZoneOffset.UTC));
        when(attemptRepository.findByIdForUpdate(attemptId)).thenAnswer(invocation -> {
            transactions.setClock(Clock.fixed(beforeLock.plusSeconds(2), ZoneOffset.UTC));
            return Optional.of(pending);
        });

        AttemptEntity result = transactions.activateAsync(attemptId, Duration.ofMinutes(2));

        assertThat(result.getStatus()).isEqualTo(AttemptStatus.PROVISIONING);
        assertThat(result.getCountsTowardBudget()).isFalse();
        assertThat(result.getStartedAt()).isNull();
        verify(statusEvents, never()).recordStatusChange(any(), any());
    }

    @Test
    void activationAfterTheFrozenDeadlineCancelsInsteadOfStarting() {
        Instant now = Instant.parse("2026-10-15T12:00:00Z");
        transactions.setClock(Clock.fixed(now, ZoneOffset.UTC));
        UUID attemptId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        AttemptEntity pending = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .status(AttemptStatus.PROVISIONING)
                .expiresAt(LocalDateTime.ofInstant(now, ZoneOffset.UTC).minusMinutes(1))
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .timeLimitMinutes(30)
                .build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(pending));
        when(academicVersions.pinned(pending)).thenReturn(version);
        when(exceptionalClosure.closeProvisioningAsCancelled(
                attemptId, "ATTEMPT_DEADLINE_PASSED_BEFORE_ACTIVATION")).thenAnswer(invocation -> {
                    pending.setStatus(AttemptStatus.FAILED);
                    pending.setClosureReason("CANCELLED");
                    return true;
                });

        AttemptEntity result = transactions.activate(attemptId, ChallengeType.THEORETICAL,
                List.of(sampleReservation(itemId, "BOOST_XP")), "hold-42");

        assertThat(result.getStatus()).isEqualTo(AttemptStatus.FAILED);
        assertThat(result.getClosureReason()).isEqualTo("CANCELLED");
        assertThat(result.getStartedAt()).isNull();
        assertThat(result.getUsedItems()).isEqualTo(itemId.toString());
        assertThat(result.getLifeHoldId()).isEqualTo("hold-42");
        verify(exceptionalClosure).closeProvisioningAsCancelled(
                attemptId, "ATTEMPT_DEADLINE_PASSED_BEFORE_ACTIVATION");
        verify(expirationScheduler, never()).scheduleExpiration(any(), any(), any());
        verify(attemptRepository, never()).saveAndFlush(any());
        verify(statusEvents, never()).recordStatusChange(any(), any());
    }

    @Test
    void recordPracticalWorkspaceFailureWritesTimestampFromConfiguredClock() {
        Instant fixedInstant = Instant.parse("2026-11-10T15:30:00Z");
        Clock fixedClock = Clock.fixed(fixedInstant, ZoneOffset.UTC);
        transactions.setClock(fixedClock);

        UUID attemptId = UUID.randomUUID();
        AttemptEntity pending = AttemptEntity.builder()
                .id(attemptId)
                .status(AttemptStatus.PROVISIONING)
                .build();
        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(pending));
        when(attemptRepository.saveAndFlush(any(AttemptEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        transactions.recordPracticalWorkspaceFailure(attemptId, "PRACTICAL_ATTEMPT_UNAVAILABLE", null);

        LocalDateTime expectedTime = LocalDateTime.ofInstant(fixedInstant, ZoneOffset.UTC);
        assertThat(pending.getWorkspacePreparationError()).isEqualTo("PRACTICAL_ATTEMPT_UNAVAILABLE");
        assertThat(pending.getWorkspacePreparationFailedAt()).isEqualTo(expectedTime);
        assertThat(pending.getUpdatedAt()).isEqualTo(expectedTime);
        verify(attemptRepository).saveAndFlush(pending);
    }

    @Test
    void recordPracticalWorkspaceFailureIgnoresNonProvisioningAttempt() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity started = AttemptEntity.builder()
                .id(attemptId)
                .status(AttemptStatus.STARTED)
                .build();
        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(started));

        transactions.recordPracticalWorkspaceFailure(attemptId, "PRACTICAL_ATTEMPT_UNAVAILABLE", null);

        assertThat(started.getWorkspacePreparationError()).isNull();
        assertThat(started.getWorkspacePreparationFailedAt()).isNull();
        verify(attemptRepository, never()).saveAndFlush(any());
    }

    @Test
    void activationCapsThePracticalDeadlineWithTheVersionDueDateBeforeStarting() {
        Instant now = Instant.parse("2026-10-15T12:00:00Z");
        transactions.setClock(Clock.fixed(now, ZoneOffset.UTC));
        LocalDateTime nowLocal = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
        UUID attemptId = UUID.randomUUID();
        AttemptEntity pending = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .status(AttemptStatus.PROVISIONING)
                .expiresAt(nowLocal.plusMinutes(60))
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .timeLimitMinutes(60)
                .onTimeLimit(TimeLimitAction.SUBMIT)
                .dueDate(nowLocal.minusMinutes(5))
                .build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(pending));
        when(academicVersions.pinned(pending)).thenReturn(version);
        when(exceptionalClosure.closeProvisioningAsCancelled(
                attemptId, "ATTEMPT_DEADLINE_PASSED_BEFORE_ACTIVATION")).thenAnswer(invocation -> {
                    pending.setStatus(AttemptStatus.FAILED);
                    return true;
                });

        AttemptEntity result = transactions.activate(attemptId, ChallengeType.PRACTICAL, List.of(), null);

        assertThat(result.getStatus()).isEqualTo(AttemptStatus.FAILED);
        verify(expirationScheduler, never()).scheduleExpiration(any(), any(), any());
        verify(attemptRepository, never()).saveAndFlush(any());
        verify(statusEvents, never()).recordStatusChange(any(), any());
    }

    @Test
    void activationAllowsAMarkLateAttemptWhoseDeadlinePassedWhileProvisioning() {
        Instant now = Instant.parse("2026-10-15T12:00:00Z");
        transactions.setClock(Clock.fixed(now, ZoneOffset.UTC));
        LocalDateTime nowLocal = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
        UUID attemptId = UUID.randomUUID();
        AttemptEntity pending = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .status(AttemptStatus.PROVISIONING)
                .expiresAt(nowLocal.minusMinutes(30))
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .onTimeLimit(TimeLimitAction.MARK_LATE)
                .dueDate(nowLocal.minusMinutes(5))
                .build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(pending));
        when(academicVersions.pinned(pending)).thenReturn(version);
        when(attemptRepository.saveAndFlush(any(AttemptEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        AttemptEntity result = transactions.activate(attemptId, ChallengeType.PRACTICAL, List.of(), null);

        assertThat(result.getStatus()).isEqualTo(AttemptStatus.STARTED);
        assertThat(result.getStartedAt()).isEqualTo(nowLocal);
        verify(exceptionalClosure, never())
                .closeProvisioningAsCancelled(any(), any());
        verify(expirationScheduler).scheduleExpiration(result, ChallengeType.PRACTICAL, version);
    }

    @Test
    void activationKeepsAStudentExceptionOpenPastTheVersionDueDate() {
        Instant now = Instant.parse("2026-11-13T12:00:00Z");
        transactions.setClock(Clock.fixed(now, ZoneOffset.UTC));
        LocalDateTime nowLocal = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
        UUID attemptId = UUID.randomUUID();
        LocalDateTime studentCloses = nowLocal.plusDays(2);
        AttemptEntity pending = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .status(AttemptStatus.PROVISIONING)
                .expiresAt(studentCloses)
                .build();
        pending.setEffectiveClosesAt(studentCloses);
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .onTimeLimit(TimeLimitAction.CLOSE)
                .dueDate(nowLocal.minusDays(1))
                .build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(pending));
        when(academicVersions.pinned(pending)).thenReturn(version);
        when(attemptRepository.saveAndFlush(any(AttemptEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        AttemptEntity result = transactions.activate(attemptId, ChallengeType.THEORETICAL, List.of(), null);

        assertThat(result.getStatus()).as("the student's closing is still ahead, so the attempt is born open")
                .isEqualTo(AttemptStatus.STARTED);
        assertThat(result.getStartedAt()).isEqualTo(nowLocal);
        verify(exceptionalClosure, never()).closeProvisioningAsCancelled(any(), any());
        verify(expirationScheduler).scheduleExpiration(result, ChallengeType.THEORETICAL, version);
    }

    @Test
    void activationCancelsAnAttemptWithoutAStudentExceptionWhenTheVersionDueDateClosed() {
        Instant now = Instant.parse("2026-11-13T12:00:00Z");
        transactions.setClock(Clock.fixed(now, ZoneOffset.UTC));
        LocalDateTime nowLocal = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
        UUID attemptId = UUID.randomUUID();
        AttemptEntity pending = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .status(AttemptStatus.PROVISIONING)
                .expiresAt(nowLocal.plusDays(2))
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .onTimeLimit(TimeLimitAction.CLOSE)
                .dueDate(nowLocal.minusDays(1))
                .build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(pending));
        when(academicVersions.pinned(pending)).thenReturn(version);

        transactions.activate(attemptId, ChallengeType.THEORETICAL, List.of(), null);

        verify(exceptionalClosure).closeProvisioningAsCancelled(
                attemptId, "ATTEMPT_DEADLINE_PASSED_BEFORE_ACTIVATION");
        verify(expirationScheduler, never()).scheduleExpiration(any(), any(), any());
    }

    @Test
    void freezesAccountingFactorsOnceAcrossReservationRetries() {
        AttemptEntity attempt = new AttemptEntity();
        UUID item = UUID.randomUUID();
        AttemptOpeningTransactions.applyReservedItems(attempt,
                List.of(new ReservedItem(item, "BOOST_COINS", new BigDecimal("2.75"))));
        AttemptOpeningTransactions.applyReservedItems(attempt,
                List.of(new ReservedItem(item, "BOOST_COINS", new BigDecimal("4.25"))));

        assertThat(attempt.getReservedItemSnapshot()).containsExactly(
                new ReservedItemSnapshot(item, "BOOST_COINS", new BigDecimal("2.75")));
        assertThat(AttemptItemViews.reserved(attempt).getFirst().multiplier()).isEqualByComparingTo("2.75");
    }

    @Test
    void activateWithItemsPersistsUsedItemsAndItemEffects() {
        UUID attemptId = UUID.randomUUID();
        UUID item1 = UUID.randomUUID();
        UUID item2 = UUID.randomUUID();

        AttemptEntity provisioningAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .status(AttemptStatus.PROVISIONING)
                .build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(provisioningAttempt));
        when(attemptRepository.saveAndFlush(any(AttemptEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        List<ReservedItem> reservedItems = List.of(
                sampleReservation(item1, "BOOST_XP"),
                sampleReservation(item2, "ABSORB_FAILURE")
        );

        AttemptEntity activated = activateWith(attemptId, ChallengeType.THEORETICAL, reservedItems);

        assertThat(activated.getStatus()).isEqualTo(AttemptStatus.STARTED);
        assertThat(activated.getUsedItems()).isEqualTo(item1 + "," + item2);
        assertThat(activated.getItemEffects()).isEqualTo("BOOST_XP,ABSORB_FAILURE");
        assertThat(activated.getStartedAt()).isNotNull();

        verify(attemptRepository).saveAndFlush(provisioningAttempt);
    }

    @Test
    void activateWithItemsHandlesNullEffectsCleanly() {
        UUID attemptId = UUID.randomUUID();
        UUID item1 = UUID.randomUUID();

        AttemptEntity provisioningAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .status(AttemptStatus.PROVISIONING)
                .build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(provisioningAttempt));
        when(attemptRepository.saveAndFlush(any(AttemptEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        List<ReservedItem> reservedItems = List.of(
                sampleReservation(item1, null)
        );

        AttemptEntity activated = activateWith(attemptId, ChallengeType.PRACTICAL, reservedItems);

        assertThat(activated.getStatus()).isEqualTo(AttemptStatus.STARTED);
        assertThat(activated.getUsedItems()).isEqualTo(item1.toString());
        assertThat(activated.getItemEffects()).isNull();

        verify(attemptRepository).saveAndFlush(provisioningAttempt);
    }

    @Test
    void activateWithItemsDeduplicatesUsedItemsIfSameItemAppearsMultipleTimes() {
        UUID attemptId = UUID.randomUUID();
        UUID item1 = UUID.randomUUID();

        AttemptEntity provisioningAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .status(AttemptStatus.PROVISIONING)
                .build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(provisioningAttempt));
        when(attemptRepository.saveAndFlush(any(AttemptEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        List<ReservedItem> reservedItems = List.of(
                sampleReservation(item1, "BOOST_XP"),
                sampleReservation(item1, "ABSORB_FAILURE")
        );

        AttemptEntity activated = activateWith(attemptId, ChallengeType.THEORETICAL, reservedItems);

        assertThat(activated.getUsedItems()).isEqualTo(item1.toString());
        assertThat(activated.getItemEffects()).isEqualTo("BOOST_XP,ABSORB_FAILURE");
    }

    @Test
    void deadlineReturnsExistingExpiresAtWhenPresent() {
        LocalDateTime expiresAt = LocalDateTime.of(2026, 10, 15, 14, 0);
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .expiresAt(expiresAt)
                .build();
        when(academicVersions.pinned(attempt)).thenReturn(new ChallengeVersionEntity());

        Instant deadline = transactions.deadline(attempt);

        assertThat(deadline).isEqualTo(expiresAt.atZone(ZoneId.systemDefault()).toInstant());
    }

    @Test
    void deadlineConversionInNonUtcZone() {
        ZoneId argentinaZone = ZoneId.of("America/Argentina/Buenos_Aires");
        Instant now = Instant.parse("2026-10-15T12:00:00Z");
        Clock fixedClock = Clock.fixed(now, argentinaZone);
        AttemptOpeningTransactions txWithZone = new AttemptOpeningTransactions(
                challengeRepository, academicVersions, attemptRepository, contentConfirmation,
                expirationScheduler, attemptOpeningRules, txManager);
        txWithZone.setCourseAiClient(courseAiClient);
        txWithZone.setExceptionalClosure(exceptionalClosure);
        txWithZone.setStatusEvents(statusEvents);
        txWithZone.setPublicationRevisionGate(usableGate());
        txWithZone.setPenaltySources(mock(XpPenaltySourceRecorder.class));
        txWithZone.setClock(fixedClock);

        LocalDateTime localDueDate = LocalDateTime.of(2026, 10, 15, 10, 0);
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .timeLimitMinutes(null)
                .dueDate(localDueDate)
                .build();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .build();

        when(academicVersions.pinned(attempt)).thenReturn(version);

        Instant deadline = txWithZone.deadline(attempt);

        assertThat(deadline).isEqualTo(Instant.parse("2026-10-15T13:00:00Z"));
        assertThat(deadline).isAfter(now);
    }

    @Test
    void provisioningPersistsRoadmapMandatoryWithVersionFallback() {
        UUID studentId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();

        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .status(ChallengeStatus.PUBLISHED)
                .type(ChallengeType.THEORETICAL)
                .currentVersion(1)
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .versionNumber(1)
                .mandatory(true)
                .retries(3)
                .build();

        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(challenge));
        when(academicVersions.current(challenge)).thenReturn(version);
        when(contentConfirmation.isConfirmed(challengeId)).thenReturn(true);
        when(attemptRepository.countBudgetAttempts(eq(TestOrganizations.TEST_ORGANIZATION), any(), any(), any(), any()))
                .thenReturn(0L);
        when(attemptRepository.saveAndFlush(any(AttemptEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        AttemptEntity overridden = provision(
                studentId, challengeId, courseId, challengeId, ChallengeCategory.NORMAL, captured(),
                new OpeningOverrides(false, NodeCustomParameters.NONE));
        AttemptEntity inherited = provision(
                studentId, challengeId, courseId, challengeId, ChallengeCategory.NORMAL, captured(),
                OpeningOverrides.NONE);
        AttemptEntity exam = provision(
                studentId, challengeId, courseId, challengeId, ChallengeCategory.NORMAL, captured(),
                new OpeningOverrides(false, NodeCustomParameters.NONE, true));

        assertThat(overridden.getIsMandatory()).isFalse();
        assertThat(inherited.getIsMandatory()).isTrue();
        assertThat(exam.getIsMandatory()).isFalse();
        assertThat(exam.getNodeIsExam()).isTrue();
    }

    @Test
    void aRecoveryOpeningLinksTheLatestDepletionStillInForceAndANormalOneLinksNothing() {
        UUID studentId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID depletionId = UUID.randomUUID();
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId).status(ChallengeStatus.PUBLISHED).type(ChallengeType.THEORETICAL)
                .currentVersion(1).build();
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(challenge));
        when(academicVersions.current(challenge)).thenReturn(ChallengeVersionEntity.builder()
                .id(UUID.randomUUID()).challengeId(challengeId).versionNumber(1).retries(1).build());
        when(contentConfirmation.isConfirmed(challengeId)).thenReturn(true);
        when(attemptRepository.saveAndFlush(any(AttemptEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(lifeDepletions.findFirstByOrganizationIdAndStudentIdAndCourseIdAndReversedFalseOrderByDebitedAtDescReceivedAtDesc(
                TestOrganizations.TEST_ORGANIZATION, studentId, courseId))
                .thenReturn(Optional.of(new AttemptLifeDepletionEntity(depletionId, UUID.randomUUID(),
                        TestOrganizations.TEST_ORGANIZATION, studentId, courseId, Instant.now(), Instant.now(),
                        false)));

        AttemptEntity recovery = provision(
                studentId, challengeId, courseId, challengeId, ChallengeCategory.RECOVERY, captured());

        assertThat(recovery.getDepletionId()).isEqualTo(depletionId);
    }

    @Test
    void provisioningPersistsTheExamFlagWithoutChangingTheNormalNumbering() {
        UUID studentId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID nodeId = UUID.randomUUID();

        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .status(ChallengeStatus.PUBLISHED)
                .type(ChallengeType.THEORETICAL)
                .currentVersion(1)
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(challengeId)
                .versionNumber(1)
                .mandatory(true)
                .retries(3)
                .build();

        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(challenge));
        when(academicVersions.current(challenge)).thenReturn(version);
        when(contentConfirmation.isConfirmed(challengeId)).thenReturn(true);
        when(attemptRepository.countBudgetAttempts(eq(TestOrganizations.TEST_ORGANIZATION), any(), any(), any(), any()))
                .thenReturn(0L);
        when(attemptRepository.saveAndFlush(any(AttemptEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        AttemptTarget target = new AttemptTarget(studentId, challengeId, courseId, nodeId);
        AttemptEntity exam = transactions.saveProvisioning(target,
                new AttemptOpeningKind(ChallengeCategory.NORMAL, true), captured(), OpeningOverrides.NONE, false);
        AttemptEntity normal = transactions.saveProvisioning(target,
                new AttemptOpeningKind(ChallengeCategory.NORMAL, false), captured(), OpeningOverrides.NONE, false);

        assertThat(exam.isExam()).isTrue();
        assertThat(exam.getCategory()).isEqualTo(ChallengeCategory.NORMAL);
        assertThat(exam.getAttemptNumber()).isEqualTo(1);
        assertThat(normal.isExam()).isFalse();
        assertThat(normal.getCategory()).isEqualTo(ChallengeCategory.NORMAL);
        assertThat(normal.getAttemptNumber()).isEqualTo(1);
    }

    @Test
    void saveProvisioningFreezesRecognizedNodeDifficultyAndDropsUnknown() {
        UUID studentId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID nodeId = UUID.randomUUID();
        ChallengeEntity challenge = ChallengeEntity.builder()
                .id(challengeId)
                .status(ChallengeStatus.PUBLISHED)
                .type(ChallengeType.THEORETICAL)
                .currentVersion(1)
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(challengeId)
                .difficulty(ChallengeDifficulty.BASIC)
                .versionNumber(1)
                .build();

        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(challenge));
        when(academicVersions.current(challenge)).thenReturn(version);
        when(contentConfirmation.isConfirmed(challengeId)).thenReturn(true);
        when(attemptRepository.countBudgetAttempts(any(), any(), any(), any(), any()))
                .thenReturn(0L);
        when(attemptRepository.saveAndFlush(any(AttemptEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        AttemptEntity recognized = provision(
                studentId, challengeId, courseId, nodeId, ChallengeCategory.NORMAL, captured(),
                new OpeningOverrides(true, new NodeCustomParameters(null, null, null, false, "hard")));
        assertThat(recognized.getNodeDifficulty()).isEqualTo("hard");

        AttemptEntity unknown = provision(
                studentId, challengeId, courseId, nodeId, ChallengeCategory.NORMAL, captured(),
                new OpeningOverrides(true, new NodeCustomParameters(null, null, null, false, "non_existent")));
        assertThat(unknown.getNodeDifficulty()).isNull();

        AttemptEntity absent = provision(
                studentId, challengeId, courseId, nodeId, ChallengeCategory.NORMAL, captured(),
                OpeningOverrides.NONE);
        assertThat(absent.getNodeDifficulty()).isNull();
    }

    @Test
    void nodeTimeLimitKeepsAPracticalAttemptAsynchronousWithNoAcademicDeadlineYet() {
        UUID studentId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        ChallengeEntity challenge = ChallengeEntity.builder()
                .id(challengeId)
                .status(ChallengeStatus.PUBLISHED)
                .type(ChallengeType.PRACTICAL)
                .currentVersion(1)
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(challengeId)
                .versionNumber(1)
                .retries(3)
                .dueDate(LocalDateTime.now().plusDays(30))
                .build();
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(challenge));
        when(academicVersions.current(challenge)).thenReturn(version);
        when(contentConfirmation.isConfirmed(challengeId)).thenReturn(true);
        when(attemptRepository.countBudgetAttempts(eq(TestOrganizations.TEST_ORGANIZATION), any(), any(), any(), any())).thenReturn(0L);
        when(attemptRepository.saveAndFlush(any(AttemptEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(attemptOpeningRules.useAsyncProvisioning(any(), any())).thenReturn(true);

        AttemptEntity saved = provision(
                studentId, challengeId, courseId, challengeId, ChallengeCategory.NORMAL, captured(),
                new OpeningOverrides(null, new NodeCustomParameters(45, null, null, false)));

        verify(attemptOpeningRules).useAsyncProvisioning(ChallengeType.PRACTICAL, 45);
        assertThat(saved.getCountsTowardBudget()).isFalse();
        assertThat(saved.getStartedAt()).isNull();
        assertThat(saved.getExpiresAt()).isNull();
    }

    @Test
    void provisioningWithoutGateOrVersionFlagLeavesMandatoryUnresolved() {
        UUID studentId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();

        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .status(ChallengeStatus.PUBLISHED)
                .type(ChallengeType.THEORETICAL)
                .currentVersion(1)
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .versionNumber(1)
                .mandatory(null)
                .retries(3)
                .build();

        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(challenge));
        when(academicVersions.current(challenge)).thenReturn(version);
        when(contentConfirmation.isConfirmed(challengeId)).thenReturn(true);
        when(attemptRepository.countBudgetAttempts(eq(TestOrganizations.TEST_ORGANIZATION), any(), any(), any(), any()))
                .thenReturn(0L);
        when(attemptRepository.saveAndFlush(any(AttemptEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // The mocked repository returns the pre-persist entity; real JPA normalizes null to false in @PrePersist.
        AttemptEntity unresolved = provision(
                studentId, challengeId, courseId, challengeId, ChallengeCategory.NORMAL, captured(), OpeningOverrides.NONE);

        assertThat(unresolved.getIsMandatory()).isNull();
    }

    @Test
    void persistsExpiresAtBeforeActivationAndMatchesDeadline() {
        UUID studentId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        transactions.setClock(Clock.fixed(Instant.parse("2026-10-15T12:00:00Z"), ZoneOffset.UTC));
        LocalDateTime localDueDate = LocalDateTime.of(2026, 10, 15, 20, 0);

        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .status(ChallengeStatus.PUBLISHED)
                .type(ChallengeType.PRACTICAL)
                .currentVersion(1)
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .versionNumber(1)
                .timeLimitMinutes(60)
                .dueDate(localDueDate)
                .mandatory(false)
                .retries(3)
                .build();

        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(challenge));
        when(academicVersions.current(challenge)).thenReturn(version);
        when(contentConfirmation.isConfirmed(challengeId)).thenReturn(true);
        when(academicVersions.pinned(any(AttemptEntity.class))).thenReturn(version);
        when(attemptRepository.countBudgetAttempts(eq(TestOrganizations.TEST_ORGANIZATION), any(), any(), any(), any()))
                .thenReturn(0L);
        when(attemptRepository.saveAndFlush(any(AttemptEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        AttemptEntity saved = provision(
                studentId, challengeId, courseId, challengeId, ChallengeCategory.NORMAL, captured(), OpeningOverrides.NONE);

        assertThat(saved.getExpiresAt()).isNotNull();
        Instant sentDeadline = transactions.deadline(saved);
        assertThat(sentDeadline).isNotNull();

        when(attemptRepository.findByIdForUpdate(saved.getId())).thenReturn(Optional.of(saved));
        AttemptEntity activated = transactions.activate(saved.getId(), ChallengeType.PRACTICAL, List.of(), null);

        assertThat(activated.getExpiresAt()).isEqualTo(saved.getExpiresAt());
        assertThat(transactions.deadline(activated)).isEqualTo(sentDeadline);
    }

    @Test
    void theoreticalEffectiveDeadlineIsFrozenBeforeRemoteProvisioningAndReusedAtActivation() {
        UUID studentId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        Clock fixedClock = Clock.fixed(Instant.parse("2026-10-15T12:00:00Z"), ZoneOffset.UTC);
        transactions.setClock(fixedClock);
        LocalDateTime now = LocalDateTime.ofInstant(fixedClock.instant(), ZoneOffset.UTC);
        LocalDateTime dueDate = now.plusMinutes(35);

        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .status(ChallengeStatus.PUBLISHED)
                .type(ChallengeType.THEORETICAL)
                .currentVersion(1)
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .versionNumber(1)
                .timeLimitMinutes(60)
                .dueDate(dueDate)
                .mandatory(false)
                .retries(3)
                .build();

        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(challenge));
        when(academicVersions.current(challenge)).thenReturn(version);
        when(contentConfirmation.isConfirmed(challengeId)).thenReturn(true);
        when(academicVersions.pinned(any(AttemptEntity.class))).thenReturn(version);
        when(attemptRepository.countBudgetAttempts(eq(TestOrganizations.TEST_ORGANIZATION), any(), any(), any(), any()))
                .thenReturn(0L);
        when(attemptRepository.saveAndFlush(any(AttemptEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        AttemptEntity provisioning = provision(
                studentId, challengeId, courseId, challengeId, ChallengeCategory.NORMAL, captured());
        LocalDateTime frozenDeadline = dueDate;
        Instant closesAt = transactions.deadline(provisioning);
        assertThat(provisioning.getExpiresAt()).isEqualTo(frozenDeadline);
        assertThat(closesAt).isEqualTo(frozenDeadline.toInstant(ZoneOffset.UTC));

        when(attemptRepository.findByIdForUpdate(provisioning.getId())).thenReturn(Optional.of(provisioning));
        AttemptEntity activated = transactions.activate(
                provisioning.getId(), ChallengeType.THEORETICAL, List.of(), null);

        assertThat(activated.getExpiresAt()).isEqualTo(frozenDeadline);
        assertThat(transactions.deadline(activated)).isEqualTo(closesAt);
        assertThat(transactions.timeLimitAction(activated)).isEqualTo(TimeLimitAction.SUBMIT);
        assertThat(transactions.provisioningTerms(activated).onTimeLimit())
                .isEqualTo(TimeLimitAction.SUBMIT);
        verify(expirationScheduler).scheduleExpiration(activated, ChallengeType.THEORETICAL, version);
    }

    @Test
    void deadlineComputesFromTimeLimitAndDueDateWhenNotYetExpired() {
        LocalDateTime dueDate = LocalDateTime.now().plusDays(2);
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .timeLimitMinutes(60)
                .dueDate(dueDate)
                .build();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .build();

        when(academicVersions.pinned(attempt)).thenReturn(version);

        Instant deadline = transactions.deadline(attempt);

        assertThat(deadline).isNotNull();
        assertThat(deadline).isAfter(Instant.now().plusSeconds(3500));
        assertThat(deadline).isBefore(Instant.now().plusSeconds(3700));
    }

    @Test
    void deadlineUsesTimeLimitWhenThereIsNoDueDate() {
        Instant now = Instant.parse("2026-10-16T10:00:00Z");
        transactions.setClock(Clock.fixed(now, ZoneOffset.UTC));
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .timeLimitMinutes(5)
                .dueDate(null)
                .build();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .createdAt(LocalDateTime.ofInstant(now, ZoneOffset.UTC))
                .build();
        when(academicVersions.pinned(attempt)).thenReturn(version);

        assertThat(transactions.deadline(attempt)).isEqualTo(Instant.parse("2026-10-16T10:05:00Z"));
    }

    @Test
    void deadlineUsesEarlierDueDateInsteadOfLongerTimeLimit() {
        Instant now = Instant.parse("2026-10-16T10:00:00Z");
        transactions.setClock(Clock.fixed(now, ZoneOffset.UTC));
        LocalDateTime dueDate = LocalDateTime.of(2026, 10, 16, 10, 2);
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .timeLimitMinutes(10)
                .dueDate(dueDate)
                .build();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .createdAt(LocalDateTime.ofInstant(now, ZoneOffset.UTC))
                .build();
        when(academicVersions.pinned(attempt)).thenReturn(version);

        assertThat(transactions.deadline(attempt)).isEqualTo(Instant.parse("2026-10-16T10:02:00Z"));
    }

    @Test
    void deadlineReturnsNullWhenUnlimitedAndNoDueDate() {
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .timeLimitMinutes(null)
                .dueDate(null)
                .build();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .build();

        when(academicVersions.pinned(attempt)).thenReturn(version);

        Instant deadline = transactions.deadline(attempt);

        assertThat(deadline).isNull();
    }

    @Test
    void itemReservationPolicyUsesTheAttemptPinnedVersion() {
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .challengeVersionId(UUID.randomUUID())
                .build();
        ChallengeVersionEntity pinned = ChallengeVersionEntity.builder()
                .id(attempt.getChallengeVersionId())
                .itemsAllowed(true)
                .allowedItemEffects("SHIELD")
                .maxItemsPerAttempt(1)
                .build();
        when(academicVersions.pinned(attempt)).thenReturn(pinned);

        assertThat(transactions.itemReservationPolicy(attempt))
                .isEqualTo(new ItemReservationPolicy(true, List.of("SHIELD"), 1));
    }

    @Test
    void provisioningTermsReadThePinnedVersionOnceAndMatchTheSeparateRules() {
        AttemptEntity lastAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .challengeVersionId(UUID.randomUUID())
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(3)
                .effectiveRetries(2)
                .createdAt(LocalDateTime.of(2026, 10, 13, 10, 0))
                .build();
        ChallengeVersionEntity pinned = ChallengeVersionEntity.builder()
                .id(lastAttempt.getChallengeVersionId())
                .retries(2)
                .timeLimitMinutes(90)
                .itemsAllowed(true)
                .allowedItemEffects("SHIELD")
                .maxItemsPerAttempt(1)
                .build();
        when(academicVersions.pinned(lastAttempt)).thenReturn(pinned);

        AttemptOpeningTransactions.ProvisioningTerms terms = transactions.provisioningTerms(lastAttempt);

        verify(academicVersions).pinned(lastAttempt);
        assertThat(terms.lifeAtStake()).isTrue();
        assertThat(terms.itemPolicy()).isEqualTo(new ItemReservationPolicy(true, List.of("SHIELD"), 1));
        assertThat(terms.deadline()).isNotNull().isEqualTo(transactions.deadline(lastAttempt));
        assertThat(terms.lifeAtStake()).isEqualTo(transactions.lifeAtStake(lastAttempt));
        assertThat(terms.itemPolicy()).isEqualTo(transactions.itemReservationPolicy(lastAttempt));
    }

    @Test
    void provisioningTermsReportTheDecidedExamFlagOnly() {
        UUID versionId = UUID.randomUUID();
        when(academicVersions.pinned(any(AttemptEntity.class)))
                .thenReturn(ChallengeVersionEntity.builder().id(versionId).retries(2).build());

        for (Boolean frozen : new Boolean[] {Boolean.TRUE, Boolean.FALSE, null}) {
            AttemptEntity retried = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                    .id(UUID.randomUUID())
                    .challengeVersionId(versionId)
                    .category(ChallengeCategory.NORMAL)
                    .attemptNumber(1)
                    .createdAt(LocalDateTime.of(2026, 10, 13, 10, 0))
                    .effectiveRetries(2)
                    .nodeIsExam(frozen)
                    .build();

            // `node_is_exam` is what Roadmap reported, not the decision of the opening.
            assertThat(transactions.provisioningTerms(retried).isExam()).isFalse();
        }
    }

    @Test
    void provisioningTermsNeverStakeALifeOnAnLlmAttempt() {
        AttemptEntity llmAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .challengeVersionId(UUID.randomUUID())
                .category(ChallengeCategory.LLM)
                .attemptNumber(1)
                .build();
        when(academicVersions.pinned(llmAttempt)).thenReturn(ChallengeVersionEntity.builder().retries(0).build());

        assertThat(transactions.provisioningTerms(llmAttempt).lifeAtStake()).isFalse();
    }

    @Test
    void provisioningTermsNeverStakeALifeOnAnExamAttempt() {
        UUID versionId = UUID.randomUUID();
        when(academicVersions.pinned(any(AttemptEntity.class)))
                .thenReturn(ChallengeVersionEntity.builder().id(versionId).retries(1).build());
        AttemptEntity exam = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .challengeVersionId(versionId)
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(2)
                .effectiveRetries(1)
                .isExam(true)
                .build();
        AttemptEntity normal = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .challengeVersionId(versionId)
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(2)
                .effectiveRetries(1)
                .build();

        assertThat(transactions.lifeAtStake(exam)).isFalse();
        assertThat(transactions.provisioningTerms(exam).lifeAtStake()).isFalse();
        assertThat(transactions.provisioningTerms(exam).isExam()).isTrue();
        assertThat(transactions.lifeAtStake(normal)).isTrue();
        assertThat(transactions.provisioningTerms(normal).isExam()).isFalse();
    }

    @Test
    void provisioningTermsReadLlmAllowedFromThePinnedVersion() {
        AttemptEntity attempt = AttemptEntity.builder()
                .id(UUID.randomUUID())
                .challengeVersionId(UUID.randomUUID())
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(1)
                .effectiveRetries(0)
                .build();
        ChallengeVersionEntity pinned = ChallengeVersionEntity.builder()
                .id(attempt.getChallengeVersionId())
                .retries(0)
                .llmAllowed(false)
                .build();
        when(academicVersions.pinned(attempt)).thenReturn(pinned);

        assertThat(transactions.provisioningTerms(attempt).llmAllowed()).isFalse();
    }

    @Test
    void provisioningTermsDefaultLlmAllowedToTrueForOlderVersions() {
        AttemptEntity attempt = AttemptEntity.builder()
                .id(UUID.randomUUID())
                .challengeVersionId(UUID.randomUUID())
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(1)
                .effectiveRetries(0)
                .build();
        ChallengeVersionEntity pinned = ChallengeVersionEntity.builder()
                .id(attempt.getChallengeVersionId())
                .retries(0)
                .llmAllowed(null)
                .build();
        when(academicVersions.pinned(attempt)).thenReturn(pinned);

        assertThat(transactions.provisioningTerms(attempt).llmAllowed()).isTrue();
    }

    @Test
    void provisioningTermsSetsLlmAllowedFalseWhenCourseHasAiDisabled() {
        UUID courseId = UUID.randomUUID();
        when(courseAiClient.isAiEnabled(courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(false);
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .courseId(courseId)
                .challengeVersionId(UUID.randomUUID())
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(1)
                .effectiveRetries(0)
                .build();
        ChallengeVersionEntity pinned = ChallengeVersionEntity.builder()
                .id(attempt.getChallengeVersionId())
                .retries(0)
                .llmAllowed(true)
                .build();
        when(academicVersions.pinned(attempt)).thenReturn(pinned);

        assertThat(transactions.provisioningTerms(attempt).llmAllowed()).isFalse();
    }

    @Test
    void provisioningTermsLetTheNodeAiDecisionWinOverThePinnedVersion() {
        UUID versionId = UUID.randomUUID();
        when(academicVersions.pinned(any(AttemptEntity.class)))
                .thenReturn(ChallengeVersionEntity.builder().id(versionId).retries(0).llmAllowed(false).build());
        AttemptEntity nodeOn = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .challengeVersionId(versionId)
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(1)
                .effectiveRetries(0)
                .nodeUsesAi(Boolean.TRUE)
                .nodeAiRoles("TUTOR,CORRECTOR")
                .build();

        AttemptOpeningTransactions.ProvisioningTerms terms = transactions.provisioningTerms(nodeOn);

        assertThat(terms.llmAllowed()).isTrue();
        assertThat(terms.aiRoles()).containsExactly("TUTOR", "CORRECTOR");
    }

    @Test
    void provisioningTermsDenyAiForIdeTutorialEvenWhenNodeAndVersionAllowIt() {
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(
                ChallengeEntity.builder().id(challengeId).type(ChallengeType.PRACTICAL).ideTutorial(true).build()));
        when(academicVersions.pinned(any(AttemptEntity.class)))
                .thenReturn(ChallengeVersionEntity.builder().id(versionId).retries(0).llmAllowed(true).build());
        AttemptEntity tutorial = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(1)
                .effectiveRetries(0)
                .nodeUsesAi(Boolean.TRUE)
                .nodeAiPolicy(AiPolicy.AGENT)
                .nodeAiRoles("TUTOR,CORRECTOR")
                .build();

        AttemptOpeningTransactions.ProvisioningTerms terms = transactions.provisioningTerms(tutorial);

        assertThat(terms.llmAllowed()).isFalse();
        assertThat(terms.aiRoles()).isEmpty();
        assertThat(transactions.effectiveAiPolicy(tutorial, terms.llmAllowed())).isEqualTo(AiPolicy.NONE);
    }

    private AttemptEntity aiAttempt(UUID versionId, AiPolicy nodePolicy, boolean exam) {
        return AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .challengeVersionId(versionId)
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(1)
                .effectiveRetries(0)
                .isExam(exam)
                .nodeAiPolicy(nodePolicy)
                .build();
    }

    private ChallengeVersionEntity version(UUID versionId, AiPolicy tutorMode) {
        return ChallengeVersionEntity.builder()
                .id(versionId).retries(0).llmAllowed(true).tutorMode(tutorMode).build();
    }

    @Test
    void anExamNodeKeepsItsOwnPolicyWhateverTheChallengeTutorMode() {
        UUID versionId = UUID.randomUUID();
        when(academicVersions.pinned(any(AttemptEntity.class)))
                .thenReturn(version(versionId, AiPolicy.SOCRATIC_TUTOR));

        assertThat(transactions.effectiveAiPolicy(aiAttempt(versionId, AiPolicy.AGENT, true), true))
                .isEqualTo(AiPolicy.AGENT);
    }

    @Test
    void aPracticeNodeKeepsItsAgentPolicyWhateverTheChallengeTutorMode() {
        UUID versionId = UUID.randomUUID();
        when(academicVersions.pinned(any(AttemptEntity.class)))
                .thenReturn(version(versionId, AiPolicy.SOCRATIC_TUTOR));

        assertThat(transactions.effectiveAiPolicy(aiAttempt(versionId, AiPolicy.AGENT, false), true))
                .isEqualTo(AiPolicy.AGENT);
    }

    @Test
    void aNodeWithoutPolicyInheritsTheChallengeTutorModeOnAnExamAndInPractice() {
        UUID versionId = UUID.randomUUID();
        when(academicVersions.pinned(any(AttemptEntity.class))).thenReturn(version(versionId, AiPolicy.ASSISTED));

        assertThat(transactions.effectiveAiPolicy(aiAttempt(versionId, null, true), true))
                .isEqualTo(AiPolicy.ASSISTED);
        assertThat(transactions.effectiveAiPolicy(aiAttempt(versionId, null, false), true))
                .isEqualTo(AiPolicy.ASSISTED);
    }

    @Test
    void aNodeThatTurnsTheAiOffStaysOffWhateverTheChallengeTutorMode() {
        UUID versionId = UUID.randomUUID();
        when(academicVersions.pinned(any(AttemptEntity.class))).thenReturn(version(versionId, AiPolicy.AGENT));

        assertThat(transactions.effectiveAiPolicy(aiAttempt(versionId, AiPolicy.NONE, false), true))
                .isEqualTo(AiPolicy.NONE);
    }

    @Test
    void aVersionThatOnlyHasTheLegacyCeilingInheritsItAsTheTutorMode() {
        UUID versionId = UUID.randomUUID();
        when(academicVersions.pinned(any(AttemptEntity.class))).thenReturn(ChallengeVersionEntity.builder()
                .id(versionId).retries(0).llmAllowed(true).assessmentAiCeiling(AiPolicy.AGENT).build());

        assertThat(transactions.effectiveAiPolicy(aiAttempt(versionId, null, true), true))
                .isEqualTo(AiPolicy.AGENT);
    }

    @Test
    void aLegacyVersionWithoutTutorModeStaysOnTheSocraticTutor() {
        UUID versionId = UUID.randomUUID();
        when(academicVersions.pinned(any(AttemptEntity.class))).thenReturn(
                ChallengeVersionEntity.builder().id(versionId).retries(0).llmAllowed(true).build());

        assertThat(transactions.effectiveAiPolicy(aiAttempt(versionId, null, true), true))
                .isEqualTo(AiPolicy.SOCRATIC_TUTOR);
        assertThat(transactions.effectiveAiPolicy(aiAttempt(versionId, null, false), true))
                .isEqualTo(AiPolicy.SOCRATIC_TUTOR);
        assertThat(transactions.effectiveAiPolicy(aiAttempt(versionId, AiPolicy.AGENT, false), false))
                .isEqualTo(AiPolicy.NONE);
    }

    @Test
    void effectiveAiPolicyIgnoresTheNodePolicyWhenTheOverrideIsDisabled() {
        transactions.setNodeAiOverride(false);
        UUID versionId = UUID.randomUUID();
        when(academicVersions.pinned(any(AttemptEntity.class))).thenReturn(version(versionId, AiPolicy.ASSISTED));

        assertThat(transactions.effectiveAiPolicy(aiAttempt(versionId, AiPolicy.NONE, false), true))
                .isEqualTo(AiPolicy.ASSISTED);
        assertThat(transactions.effectiveAiPolicy(aiAttempt(versionId, AiPolicy.AGENT, false), true))
                .isEqualTo(AiPolicy.ASSISTED);
        assertThat(transactions.effectiveAiPolicy(aiAttempt(versionId, AiPolicy.AGENT, false), false))
                .isEqualTo(AiPolicy.NONE);
    }

    @Test
    void effectiveAiPolicyAppliesTheNodePolicyWhenTheOverrideIsEnabled() {
        transactions.setNodeAiOverride(true);
        UUID versionId = UUID.randomUUID();
        when(academicVersions.pinned(any(AttemptEntity.class))).thenReturn(version(versionId, AiPolicy.ASSISTED));

        assertThat(transactions.effectiveAiPolicy(aiAttempt(versionId, AiPolicy.AGENT, false), true))
                .isEqualTo(AiPolicy.AGENT);
    }

    @Test
    void freezeAiPolicyIgnoresTheNodePolicyWhenTheOverrideIsDisabled() {
        transactions.setNodeAiOverride(false);
        UUID versionId = UUID.randomUUID();
        when(academicVersions.pinned(any(AttemptEntity.class))).thenReturn(version(versionId, AiPolicy.ASSISTED));
        AttemptEntity attempt = aiAttempt(versionId, AiPolicy.AGENT, false);
        when(attemptRepository.findByIdForUpdate(attempt.getId())).thenReturn(Optional.of(attempt));
        when(attemptRepository.saveAndFlush(any(AttemptEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        assertThat(transactions.freezeAiPolicy(attempt.getId(), true)).isEqualTo(AiPolicy.ASSISTED);
        assertThat(attempt.getAiPolicy()).isEqualTo(AiPolicy.ASSISTED);
    }

    @Test
    void freezeAiPolicyPersistsOnceAndKeepsTheFrozenValueWhenTheTutorModeChanges() {
        UUID versionId = UUID.randomUUID();
        when(academicVersions.pinned(any(AttemptEntity.class))).thenReturn(version(versionId, AiPolicy.AGENT));
        AttemptEntity attempt = aiAttempt(versionId, null, true);
        when(attemptRepository.findByIdForUpdate(attempt.getId())).thenReturn(Optional.of(attempt));
        when(attemptRepository.saveAndFlush(any(AttemptEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        assertThat(transactions.freezeAiPolicy(attempt.getId(), true)).isEqualTo(AiPolicy.AGENT);
        assertThat(attempt.getAiPolicy()).isEqualTo(AiPolicy.AGENT);

        when(academicVersions.pinned(any(AttemptEntity.class)))
                .thenReturn(version(versionId, AiPolicy.SOCRATIC_TUTOR));
        assertThat(transactions.freezeAiPolicy(attempt.getId(), true)).isEqualTo(AiPolicy.AGENT);
        assertThat(transactions.effectiveAiPolicy(attempt, true)).isEqualTo(AiPolicy.AGENT);
        verify(attemptRepository).saveAndFlush(attempt);
    }

    @Test
    void provisioningTermsLetTheNodeAiDecisionVetoThePinnedVersion() {
        UUID versionId = UUID.randomUUID();
        when(academicVersions.pinned(any(AttemptEntity.class)))
                .thenReturn(ChallengeVersionEntity.builder().id(versionId).retries(0).llmAllowed(true).build());
        AttemptEntity nodeOff = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .challengeVersionId(versionId)
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(1)
                .effectiveRetries(0)
                .nodeUsesAi(Boolean.FALSE)
                .build();

        AttemptOpeningTransactions.ProvisioningTerms terms = transactions.provisioningTerms(nodeOff);

        assertThat(terms.llmAllowed()).isFalse();
        // The node set no roles, so the challenge evaluator stays in charge.
        assertThat(terms.aiRoles()).isNull();
    }

    @Test
    void provisioningTermsKeepTheCohortVetoOverTheNodeAiDecision() {
        when(courseAiClient.isAiEnabled(any(), any())).thenReturn(false);
        AttemptEntity nodeOn = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .challengeVersionId(UUID.randomUUID())
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(1)
                .effectiveRetries(0)
                .nodeUsesAi(Boolean.TRUE)
                .nodeAiRoles("TUTOR")
                .build();
        when(academicVersions.pinned(nodeOn))
                .thenReturn(ChallengeVersionEntity.builder().id(nodeOn.getChallengeVersionId())
                        .retries(0).llmAllowed(true).build());

        AttemptOpeningTransactions.ProvisioningTerms terms = transactions.provisioningTerms(nodeOn);

        assertThat(terms.llmAllowed()).isFalse();
        // The cohort veto cancels every role, not only the tutor: the corrector would pick the
        // LLM evaluator on its own and bypass the cohort.
        assertThat(terms.aiRoles()).isEmpty();
    }

    @Test
    void provisioningTermsCancelTheCorrectorRoleWhenTheCohortHasNoAi() {
        when(courseAiClient.isAiEnabled(any(), any())).thenReturn(false);
        AttemptEntity nodeOn = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .challengeVersionId(UUID.randomUUID())
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(1)
                .effectiveRetries(0)
                .nodeUsesAi(Boolean.TRUE)
                .nodeAiRoles("TUTOR,CORRECTOR")
                .build();
        when(academicVersions.pinned(nodeOn))
                .thenReturn(ChallengeVersionEntity.builder().id(nodeOn.getChallengeVersionId())
                        .retries(0).llmAllowed(true).build());

        AttemptOpeningTransactions.ProvisioningTerms terms = transactions.provisioningTerms(nodeOn);

        assertThat(terms.llmAllowed()).isFalse();
        assertThat(terms.aiRoles()).isEmpty();
    }

    @Test
    void provisioningTermsCancelEveryRoleWhenTheNodeTurnsTheAiOff() {
        AttemptEntity nodeOff = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .challengeVersionId(UUID.randomUUID())
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(1)
                .effectiveRetries(0)
                .nodeUsesAi(Boolean.FALSE)
                .nodeAiRoles("CORRECTOR")
                .build();
        when(academicVersions.pinned(nodeOff))
                .thenReturn(ChallengeVersionEntity.builder().id(nodeOff.getChallengeVersionId())
                        .retries(0).llmAllowed(true).build());

        AttemptOpeningTransactions.ProvisioningTerms terms = transactions.provisioningTerms(nodeOff);

        assertThat(terms.llmAllowed()).isFalse();
        assertThat(terms.aiRoles()).isEmpty();
    }

    @Test
    void provisioningTermsIgnoreNodeAiSettingsWhenTheOverrideIsDisabled() {
        transactions.setNodeAiOverride(false);
        AttemptEntity nodeOn = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .challengeVersionId(UUID.randomUUID())
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(1)
                .effectiveRetries(0)
                .nodeUsesAi(Boolean.TRUE)
                .nodeAiRoles("TUTOR")
                .build();
        when(academicVersions.pinned(nodeOn))
                .thenReturn(ChallengeVersionEntity.builder().id(nodeOn.getChallengeVersionId())
                        .retries(0).llmAllowed(false).build());

        AttemptOpeningTransactions.ProvisioningTerms terms = transactions.provisioningTerms(nodeOn);

        assertThat(terms.llmAllowed()).isFalse();
        assertThat(terms.aiRoles()).isNull();
    }

    @Test
    void itemReservationPolicyCannotWidenTheVersionList() {
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .nodeAllowedItemTypes("COIN_MULTIPLIER")
                .build();
        when(academicVersions.pinned(attempt)).thenReturn(ChallengeVersionEntity.builder()
                .itemsAllowed(true).allowedItemEffects("SHIELD").maxItemsPerAttempt(1).build());

        ItemReservationPolicy policy = transactions.itemReservationPolicy(attempt);

        assertThat(policy.itemsAllowed()).isFalse();
        assertThat(policy.allowedEffects()).isEmpty();
    }

    @Test
    void itemReservationPolicyForbidsEveryItemWhenTheNodeFrozeAnEmptyList() {
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .nodeAllowedItemTypes("")
                .build();
        when(academicVersions.pinned(attempt)).thenReturn(ChallengeVersionEntity.builder()
                .itemsAllowed(true).allowedItemEffects("SHIELD").maxItemsPerAttempt(2).build());

        assertThat(transactions.itemReservationPolicy(attempt)).isEqualTo(ItemReservationPolicy.disabled());
    }

    @Test
    void itemReservationPolicyKeepsNarrowingWithTheNodeListWhenTheOverrideIsDisabled() {
        transactions.setNodeItemOverride(false);
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .nodeAllowedItemTypes("COIN_MULTIPLIER")
                .build();
        when(academicVersions.pinned(attempt)).thenReturn(ChallengeVersionEntity.builder()
                .itemsAllowed(true).allowedItemEffects("SHIELD").maxItemsPerAttempt(1).build());

        ItemReservationPolicy policy = transactions.itemReservationPolicy(attempt);

        // The frozen list already narrowed the version before this override existed: turning the
        // override off must not widen it back.
        assertThat(policy.itemsAllowed()).isFalse();
        assertThat(policy.allowedEffects()).isEmpty();
    }

    private AttemptEntity openPractical(UUID challengeId, boolean ideTutorial) {
        ChallengeEntity challenge = ChallengeEntity.builder().id(challengeId).status(ChallengeStatus.PUBLISHED)
                .type(ChallengeType.PRACTICAL).currentVersion(1).ideTutorial(ideTutorial).build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder().id(UUID.randomUUID())
                .challengeId(challengeId).versionNumber(1).retries(0).build();
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(challenge));
        when(academicVersions.current(challenge)).thenReturn(version);
        when(contentConfirmation.isConfirmed(challengeId)).thenReturn(true);
        when(attemptRepository.countBudgetAttempts(any(), any(), any(), any(), any())).thenReturn(0L);
        when(attemptRepository.saveAndFlush(any(AttemptEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        return transactions.saveProvisioning(
                new AttemptTarget(UUID.randomUUID(), challengeId, UUID.randomUUID(), UUID.randomUUID()),
                new AttemptOpeningKind(ChallengeCategory.NORMAL, false), captured(), OpeningOverrides.NONE, false);
    }

    @Test
    void theIdeTutorialAttemptIsBornWithoutRewardsAndWithoutALifeAtStake() {
        AttemptEntity attempt = openPractical(UUID.randomUUID(), true);

        assertThat(attempt.isRewardsSuppressed()).isTrue();
        // retries = 0: this is the last allowed attempt, which would stake a life on any other challenge
        assertThat(attempt.requireEffectiveRetries()).isZero();
        assertThat(transactions.lifeAtStake(attempt)).isFalse();
        assertThat(attempt.getLifeHoldId()).isNull();
    }

    @Test
    void aNormalAttemptKeepsItsRewardsAndItsLifeAtStake() {
        AttemptEntity attempt = openPractical(UUID.randomUUID(), false);

        assertThat(attempt.isRewardsSuppressed()).isFalse();
        assertThat(transactions.lifeAtStake(attempt)).isTrue();
    }

    @Test
    void saveProvisioningFreezesNodeAiAndItemOverrides() {
        UUID studentId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID nodeId = UUID.randomUUID();
        ChallengeEntity challenge = ChallengeEntity.builder()
                .id(challengeId)
                .status(ChallengeStatus.PUBLISHED)
                .type(ChallengeType.THEORETICAL)
                .currentVersion(1)
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(challengeId)
                .versionNumber(1)
                .build();

        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(challenge));
        when(academicVersions.current(challenge)).thenReturn(version);
        when(contentConfirmation.isConfirmed(challengeId)).thenReturn(true);
        when(attemptRepository.countBudgetAttempts(any(), any(), any(), any(), any()))
                .thenReturn(0L);
        when(attemptRepository.saveAndFlush(any(AttemptEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        AttemptEntity frozen = transactions.saveProvisioning(
                new AttemptTarget(studentId, challengeId, courseId, nodeId),
                new AttemptOpeningKind(ChallengeCategory.NORMAL, false), captured(),
                new OpeningOverrides(null, new NodeCustomParameters(null, null, List.of("SHIELD"), false, null,
                        Boolean.TRUE, List.of("TUTOR", "CORRECTOR"), Boolean.TRUE)), false);
        assertThat(frozen.getNodeUsesAi()).isTrue();
        assertThat(frozen.getNodeAiRoles()).isEqualTo("TUTOR,CORRECTOR");
        assertThat(frozen.getNodeItemsAllowed()).isTrue();

        AttemptEntity inherited = transactions.saveProvisioning(
                new AttemptTarget(studentId, challengeId, courseId, nodeId),
                new AttemptOpeningKind(ChallengeCategory.NORMAL, false), captured(),
                OpeningOverrides.NONE, false);
        assertThat(inherited.getNodeUsesAi()).isNull();
        assertThat(inherited.getNodeAiRoles()).isNull();
        assertThat(inherited.getNodeItemsAllowed()).isNull();
    }

    @Test
    void itemReservationPolicyDefaultsOlderVersionsToUnrestricted() {
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(UUID.randomUUID()).build();
        when(academicVersions.pinned(attempt)).thenReturn(new ChallengeVersionEntity());

        assertThat(transactions.itemReservationPolicy(attempt)).isEqualTo(ItemReservationPolicy.unrestricted());
    }

    @Test
    void activatingWithNullReservedItemsKeepsTheAttemptFreeOfUsedItems() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity provisioningAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .status(AttemptStatus.PROVISIONING)
                .build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(provisioningAttempt));
        when(attemptRepository.saveAndFlush(any(AttemptEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        AttemptEntity activated = activateWith(
                attemptId, ChallengeType.THEORETICAL, null);

        assertThat(activated.getStatus()).isEqualTo(AttemptStatus.STARTED);
        assertThat(activated.getUsedItems()).isNull();
        assertThat(activated.getItemEffects()).isNull();
        verify(attemptRepository).saveAndFlush(provisioningAttempt);
    }

    @Test
    void activatingWithPlainInstanceIdsStoresThemWithoutEffects() {
        UUID attemptId = UUID.randomUUID();
        UUID item1 = UUID.randomUUID();
        UUID item2 = UUID.randomUUID();
        AttemptEntity provisioningAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .status(AttemptStatus.PROVISIONING)
                .build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(provisioningAttempt));
        when(attemptRepository.saveAndFlush(any(AttemptEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        AttemptEntity activated = activateWithIds(
                attemptId, ChallengeType.PRACTICAL, List.of(item1, item2));

        assertThat(activated.getStatus()).isEqualTo(AttemptStatus.STARTED);
        assertThat(activated.getUsedItems()).isEqualTo(item1 + "," + item2);
        assertThat(activated.getItemEffects()).isNull();
    }
    @Test
    void saveProvisioningThrowsValidationExceptionWhenNodeIdIsNull() {
        UUID studentId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();

        assertThatThrownBy(() -> provision(
                studentId, challengeId, courseId, null, ChallengeCategory.NORMAL, captured(),
                new OpeningOverrides(false, NodeCustomParameters.NONE)))
                .isInstanceOf(ValidationException.class);
    }

    @Test
    void activateThrowsExceptionWhenAttemptStatusIsNotProvisioning() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity submittedAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .status(AttemptStatus.SUBMITTED)
                .build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(submittedAttempt));

        assertThatThrownBy(() -> activateWithIds(attemptId, ChallengeType.THEORETICAL, List.of()))
                .isInstanceOf(TheoreticalAttemptProvisioningException.class);

        assertThatThrownBy(() -> activateWithIds(attemptId, ChallengeType.PRACTICAL, List.of()))
                .isInstanceOf(PracticalAttemptProvisioningException.class);
    }

    @Test
    void findCurrentThrowsChallengeUnavailableWhenChallengeNotPublishedOrArchived() {
        UUID studentId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();

        ChallengeEntity draftChallenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .status(ChallengeStatus.DRAFT)
                .build();

        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(draftChallenge));

        assertThatThrownBy(() -> transactions.findCurrent(studentId, challengeId, courseId))
                .isInstanceOf(ChallengeUnavailableException.class);

        ChallengeEntity archivedChallenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .status(ChallengeStatus.PUBLISHED)
                .archivedAt(LocalDateTime.now())
                .build();

        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(archivedChallenge));

        assertThatThrownBy(() -> transactions.findCurrent(studentId, challengeId, courseId))
                .isInstanceOf(ChallengeUnavailableException.class);
    }

    @Test
    void findCurrentIgnoresTheChallengeOpeningDateBecauseRoadmapOwnsIt() {
        UUID studentId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        ChallengeEntity futureChallenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .status(ChallengeStatus.PUBLISHED)
                .currentVersion(1)
                .opensAt(LocalDateTime.now().plusDays(1))
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(challengeId)
                .versionNumber(1)
                .retries(2)
                .build();

        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(futureChallenge));
        when(academicVersions.current(futureChallenge)).thenReturn(version);

        assertThat(transactions.findCurrent(studentId, challengeId, courseId)).isEmpty();
    }

    @Test
    void requireOpeningRulesThrowsChallengeVersionUnavailableWhenVersionMissing() {
        UUID studentId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();

        ChallengeEntity challengeNoVersion = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .status(ChallengeStatus.PUBLISHED)
                .currentVersion(null)
                .build();

        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(challengeNoVersion));

        assertThatThrownBy(() -> requireRules(
                studentId, challengeId, courseId, AttemptType.NORMAL, AttemptType.NORMAL))
                .isInstanceOf(ChallengeVersionUnavailableException.class);

        ChallengeEntity challengeWithVersion = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .status(ChallengeStatus.PUBLISHED)
                .currentVersion(1)
                .build();

        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(challengeWithVersion));
        when(academicVersions.current(challengeWithVersion))
                .thenThrow(new ChallengeVersionNotFoundException("Not found"));

        assertThatThrownBy(() -> requireRules(
                studentId, challengeId, courseId, AttemptType.NORMAL, AttemptType.NORMAL))
                .isInstanceOf(ChallengeVersionUnavailableException.class);
    }

    @Test
    void saveProvisioningThrowsActiveAttemptExistsWhenConcurrentConflictOccurs() {
        UUID studentId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID nodeId = UUID.randomUUID();

        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .status(ChallengeStatus.PUBLISHED)
                .type(ChallengeType.THEORETICAL)
                .currentVersion(1)
                .build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(challengeId)
                .versionNumber(1)
                .retries(2)
                .llmAllowed(false)
                .build();

        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(challenge));
        when(academicVersions.current(challenge)).thenReturn(version);
        when(attemptRepository.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId, AttemptStatus.STARTED)).thenReturn(Optional.empty());
        when(attemptRepository.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId, AttemptStatus.PROVISIONING)).thenReturn(Optional.empty());
        when(attemptRepository.existsPendingAttemptForChallengeType(eq(TestOrganizations.TEST_ORGANIZATION), any(), any(), any(), any(), any()))
                .thenReturn(false);
        when(contentConfirmation.isConfirmed(challengeId)).thenReturn(true);
        when(attemptRepository.saveAndFlush(any(AttemptEntity.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate key"));

        assertThatThrownBy(() -> provision(
                studentId, challengeId, courseId, nodeId, ChallengeCategory.NORMAL, captured(),
                new OpeningOverrides(false, NodeCustomParameters.NONE)))
                .isInstanceOf(ActiveAttemptExistsException.class);
    }

    @Test
    void saveProvisioningKeepsTheRetryLimitForExamAttemptsThatCannotPayWithALife() {
        UUID studentId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID nodeId = UUID.randomUUID();

        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .status(ChallengeStatus.PUBLISHED)
                .type(ChallengeType.THEORETICAL)
                .currentVersion(1)
                .build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(challengeId)
                .versionNumber(1)
                .retries(1)
                .llmAllowed(false)
                .build();

        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(challenge));
        when(academicVersions.current(challenge)).thenReturn(version);
        when(attemptRepository.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId, AttemptStatus.STARTED)).thenReturn(Optional.empty());
        when(attemptRepository.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId, AttemptStatus.PROVISIONING)).thenReturn(Optional.empty());
        when(attemptRepository.existsPendingAttemptForChallengeType(eq(TestOrganizations.TEST_ORGANIZATION), any(), any(), any(), any(), any()))
                .thenReturn(false);
        when(attemptRepository.countBudgetAttempts(TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId, ChallengeCategory.NORMAL)).thenReturn(2L);
        AttemptEntity firstAttempt = AttemptEntity.builder()
                .id(UUID.randomUUID())
                .studentId(studentId)
                .challengeId(challengeId)
                .courseId(courseId)
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(1)
                .effectiveRetries(1)
                .build();
        when(attemptRepository.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndCategoryOrderByAttemptNumberAsc(TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId, ChallengeCategory.NORMAL))
                .thenReturn(Optional.of(firstAttempt));

        assertThatThrownBy(() -> provisionExam(studentId, challengeId, courseId, nodeId, captured()))
                .isInstanceOf(AttemptsExhaustedException.class);
    }

    @Test
    void saveProvisioningAdmitsANormalAttemptPastTheBudgetWithTheNextNumber() {
        UUID studentId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID nodeId = UUID.randomUUID();

        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .status(ChallengeStatus.PUBLISHED)
                .type(ChallengeType.THEORETICAL)
                .currentVersion(1)
                .build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(challengeId)
                .versionNumber(1)
                .retries(1)
                .llmAllowed(false)
                .build();

        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(challenge));
        when(academicVersions.current(challenge)).thenReturn(version);
        when(contentConfirmation.isConfirmed(challengeId)).thenReturn(true);
        when(attemptRepository.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId, AttemptStatus.STARTED)).thenReturn(Optional.empty());
        when(attemptRepository.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId, AttemptStatus.PROVISIONING)).thenReturn(Optional.empty());
        when(attemptRepository.existsPendingAttemptForChallengeType(eq(TestOrganizations.TEST_ORGANIZATION), any(), any(), any(), any(), any()))
                .thenReturn(false);
        when(attemptRepository.countBudgetAttempts(TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId, ChallengeCategory.NORMAL)).thenReturn(2L);
        when(attemptRepository.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndCategoryOrderByAttemptNumberAsc(
                TestOrganizations.TEST_ORGANIZATION, studentId, challengeId, courseId, ChallengeCategory.NORMAL))
                .thenReturn(Optional.of(AttemptEntity.builder()
                        .id(UUID.randomUUID())
                        .studentId(studentId)
                        .challengeId(challengeId)
                        .courseId(courseId)
                        .category(ChallengeCategory.NORMAL)
                        .attemptNumber(1)
                        .effectiveRetries(1)
                        .build()));
        when(attemptRepository.saveAndFlush(any(AttemptEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        AttemptEntity third = provision(
                studentId, challengeId, courseId, nodeId, ChallengeCategory.NORMAL, captured(),
                new OpeningOverrides(false, NodeCustomParameters.NONE));

        assertThat(third.getAttemptNumber()).isEqualTo(3);
        assertThat(third.getEffectiveRetries()).isEqualTo(1);
        assertThat(transactions.lifeAtStake(third)).isTrue();
    }

    @Test
    void frozenSeriesAllowanceCombinesNodeRetryBudgetWithCohortCeiling() {
        UUID studentId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID nodeId = UUID.randomUUID();

        ChallengeEntity challenge = ChallengeEntity.builder()
                .id(challengeId)
                .status(ChallengeStatus.PUBLISHED)
                .type(ChallengeType.THEORETICAL)
                .currentVersion(1)
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(challengeId)
                .versionNumber(1)
                .retries(5)
                .build();

        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(challenge));
        when(academicVersions.current(challenge)).thenReturn(version);
        when(contentConfirmation.isConfirmed(challengeId)).thenReturn(true);
        when(attemptRepository.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId, AttemptStatus.STARTED)).thenReturn(Optional.empty());
        when(attemptRepository.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId, AttemptStatus.PROVISIONING)).thenReturn(Optional.empty());
        when(attemptRepository.existsPendingAttemptForChallengeType(eq(TestOrganizations.TEST_ORGANIZATION), any(), any(), any(), any(), any()))
                .thenReturn(false);
        when(attemptRepository.countBudgetAttempts(TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId, ChallengeCategory.NORMAL)).thenReturn(0L);
        when(attemptRepository.saveAndFlush(any(AttemptEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        AttemptEntity cappedByCohort = provision(
                studentId, challengeId, courseId, nodeId, ChallengeCategory.NORMAL, captured(),
                new OpeningOverrides(null, new NodeCustomParameters(null, 4, null, false)));
        AttemptEntity cappedByNode = provision(
                studentId, challengeId, courseId, nodeId, ChallengeCategory.NORMAL, captured(),
                new OpeningOverrides(null, new NodeCustomParameters(null, 1, null, false)));

        assertThat(cappedByCohort.getEffectiveRetries()).isEqualTo(3);
        assertThat(cappedByCohort.getNodeAllowedRetries()).isEqualTo(4);
        assertThat(cappedByNode.getEffectiveRetries()).isEqualTo(1);
        assertThat(cappedByNode.getNodeAllowedRetries()).isEqualTo(1);
    }

    @Test
    void saveProvisioningThrowsProvisioningExceptionWhenContentNotReady() {
        UUID studentId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID nodeId = UUID.randomUUID();

        ChallengeEntity theoreticalChallenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .status(ChallengeStatus.PUBLISHED)
                .type(ChallengeType.THEORETICAL)
                .currentVersion(1)
                .build();

        ChallengeEntity practicalChallenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .status(ChallengeStatus.PUBLISHED)
                .type(ChallengeType.PRACTICAL)
                .currentVersion(1)
                .build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(challengeId)
                .versionNumber(1)
                .retries(1)
                .llmAllowed(false)
                .build();

        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(theoreticalChallenge));
        when(academicVersions.current(theoreticalChallenge)).thenReturn(version);
        when(attemptRepository.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId, AttemptStatus.STARTED)).thenReturn(Optional.empty());
        when(attemptRepository.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId, AttemptStatus.PROVISIONING)).thenReturn(Optional.empty());
        when(attemptRepository.existsPendingAttemptForChallengeType(eq(TestOrganizations.TEST_ORGANIZATION), any(), any(), any(), any(), any()))
                .thenReturn(false);
        when(attemptRepository.countBudgetAttempts(TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId, ChallengeCategory.NORMAL)).thenReturn(0L);
        when(contentConfirmation.isConfirmed(challengeId)).thenReturn(false);

        assertThatThrownBy(() -> provision(
                studentId, challengeId, courseId, nodeId, ChallengeCategory.NORMAL, captured(),
                new OpeningOverrides(false, NodeCustomParameters.NONE)))
                .isInstanceOf(TheoreticalAttemptProvisioningException.class);

        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(practicalChallenge));
        when(academicVersions.current(practicalChallenge)).thenReturn(version);

        assertThatThrownBy(() -> provision(
                studentId, challengeId, courseId, nodeId, ChallengeCategory.NORMAL, captured(),
                new OpeningOverrides(false, NodeCustomParameters.NONE)))
                .isInstanceOf(PracticalAttemptProvisioningException.class);
    }

    @Test
    void saveProvisioningRefusesAPracticalChallengeWithoutAUsablePublicationFreeze() {
        UUID studentId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        ChallengeEntity practicalChallenge = ChallengeEntity.builder()
                .id(challengeId)
                .status(ChallengeStatus.PUBLISHED)
                .type(ChallengeType.PRACTICAL)
                .currentVersion(1)
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(challengeId)
                .versionNumber(1)
                .retries(1)
                .llmAllowed(false)
                .build();
        PublicationRevisionGate gate = mock(PublicationRevisionGate.class);
        when(gate.isPublicationUsable(practicalChallenge)).thenReturn(false);
        transactions.setPublicationRevisionGate(gate);
        transactions.setPenaltySources(mock(XpPenaltySourceRecorder.class));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(practicalChallenge));
        when(academicVersions.current(practicalChallenge)).thenReturn(version);
        when(attemptRepository.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId, AttemptStatus.STARTED)).thenReturn(Optional.empty());
        when(attemptRepository.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId, AttemptStatus.PROVISIONING)).thenReturn(Optional.empty());
        when(attemptRepository.existsPendingAttemptForChallengeType(eq(TestOrganizations.TEST_ORGANIZATION), any(), any(), any(), any(), any()))
                .thenReturn(false);
        when(attemptRepository.countBudgetAttempts(
                TestOrganizations.TEST_ORGANIZATION, studentId, challengeId, courseId, ChallengeCategory.NORMAL)).thenReturn(0L);
        when(contentConfirmation.isConfirmed(challengeId)).thenReturn(true);

        assertThatThrownBy(() -> provision(
                studentId, challengeId, courseId, UUID.randomUUID(), ChallengeCategory.NORMAL, captured(),
                new OpeningOverrides(false, NodeCustomParameters.NONE)))
                .isInstanceOf(PracticalAttemptProvisioningException.class)
                .hasMessage("The practical publication has not been frozen with Tema 05");
        verify(attemptRepository, never()).saveAndFlush(any());
    }

    @Test
    void saveProvisioningStampsTheFrozenPublicationOnAPracticalAttempt() {
        UUID studentId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        ChallengeEntity practicalChallenge = ChallengeEntity.builder()
                .id(challengeId).status(ChallengeStatus.PUBLISHED).type(ChallengeType.PRACTICAL).currentVersion(1)
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(UUID.randomUUID()).challengeId(challengeId).versionNumber(1).retries(1).llmAllowed(false).build();
        ChallengePublicationRevisionEntity freeze = ChallengePublicationRevisionEntity.builder()
                .id(UUID.randomUUID()).challengeId(challengeId).publicationId("pub-1").practicalRevision("rev-1")
                .build();
        PublicationRevisionGate gate = mock(PublicationRevisionGate.class);
        when(gate.isPublicationUsable(practicalChallenge)).thenReturn(true);
        when(gate.usableFreeze(practicalChallenge)).thenReturn(Optional.of(freeze));
        transactions.setPublicationRevisionGate(gate);
        transactions.setPenaltySources(mock(XpPenaltySourceRecorder.class));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(practicalChallenge));
        when(academicVersions.current(practicalChallenge)).thenReturn(version);
        when(attemptRepository.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                any(), any(), any(), any(), any())).thenReturn(Optional.empty());
        when(attemptRepository.existsPendingAttemptForChallengeType(eq(TestOrganizations.TEST_ORGANIZATION), any(), any(), any(), any(), any()))
                .thenReturn(false);
        when(attemptRepository.countBudgetAttempts(
                TestOrganizations.TEST_ORGANIZATION, studentId, challengeId, courseId, ChallengeCategory.NORMAL)).thenReturn(0L);
        when(contentConfirmation.isConfirmed(challengeId)).thenReturn(true);
        when(attemptRepository.saveAndFlush(any(AttemptEntity.class))).thenAnswer(call -> call.getArgument(0));

        AttemptEntity saved = provision(studentId, challengeId, courseId, UUID.randomUUID(),
                ChallengeCategory.NORMAL, captured(), new OpeningOverrides(false, NodeCustomParameters.NONE));

        assertThat(saved.getPublicationFreezeId()).isEqualTo(freeze.getId());
        assertThat(saved.getPublicationId()).isEqualTo("pub-1");
        assertThat(saved.getPublicationRevision()).isEqualTo("rev-1");
    }

    private static RewardSnapshotCapture.CapturedParameters captured() {
        return new RewardSnapshotCapture.CapturedParameters(AttemptParameterFixtures.rewardSnapshot(), 3);
    }

    @Test
    void requireOpeningRulesResolvesLlmCategoryWhenLlmAllowedAndRequested() {
        UUID studentId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();

        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .status(ChallengeStatus.PUBLISHED)
                .currentVersion(1)
                .build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(challengeId)
                .versionNumber(1)
                .llmAllowed(true)
                .build();

        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(challenge));
        when(academicVersions.current(challenge)).thenReturn(version);

        ChallengeCategory category = requireRules(
                studentId, challengeId, courseId, AttemptType.NORMAL, AttemptType.LLM);

        assertThat(category).isEqualTo(ChallengeCategory.LLM);
        InOrder admissionOrder = inOrder(txManager, attemptOpeningRules);
        admissionOrder.verify(txManager).commit(any());
        admissionOrder.verify(attemptOpeningRules).requireCategoryAllowed(
                eq(ChallengeCategory.LLM), any(), eq(courseId), any(), isNull());
    }

    @Test
    void requireOpeningRulesForwardsTheRoadmapNodeAiPolicyToTheCategoryRule() {
        UUID studentId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .status(ChallengeStatus.PUBLISHED)
                .currentVersion(1)
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(challengeId)
                .versionNumber(1)
                .llmAllowed(true)
                .build();
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(challenge));
        when(academicVersions.current(challenge)).thenReturn(version);

        transactions.requireOpeningRules(studentId, challengeId, courseId, AttemptType.NORMAL, AttemptType.LLM,
                new OpeningOverrides(null, NodeCustomParameters.NONE, null, null, false),
                new OpeningRuleContext(null, false));

        verify(attemptOpeningRules).requireCategoryAllowed(
                eq(ChallengeCategory.LLM), any(), eq(courseId), eq(TestOrganizations.TEST_ORGANIZATION), eq(false));
    }

    @Test
    void requireOpeningRulesAllowsTheFirstNormalAttemptWithoutACapturedCeiling() {
        UUID studentId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();

        ChallengeEntity challenge = ChallengeEntity.builder()
                .id(challengeId)
                .status(ChallengeStatus.PUBLISHED)
                .currentVersion(1)
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(challengeId)
                .versionNumber(1)
                .retries(2)
                .build();

        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(challenge));
        when(academicVersions.current(challenge)).thenReturn(version);
        when(attemptRepository.countBudgetAttempts(TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId, ChallengeCategory.NORMAL)).thenReturn(0L);

        ChallengeCategory category = requireRules(
                studentId, challengeId, courseId, AttemptType.NORMAL, AttemptType.NORMAL);

        assertThat(category).isEqualTo(ChallengeCategory.NORMAL);
        verify(attemptRepository, never())
                .findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndCategoryOrderByAttemptNumberAsc(eq(TestOrganizations.TEST_ORGANIZATION),
                        any(), any(), any(), any());
    }

    @Test
    void openingOutsideTheRoadmapWindowIsRejected() {
        Instant now = Instant.parse("2026-10-24T12:00:00Z");
        transactions.setClock(Clock.fixed(now, ZoneOffset.UTC));
        UUID studentId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        ChallengeEntity challenge = ChallengeEntity.builder()
                .id(challengeId)
                .status(ChallengeStatus.PUBLISHED)
                .type(ChallengeType.THEORETICAL)
                .currentVersion(1)
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(challengeId)
                .versionNumber(1)
                .retries(2)
                .build();
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(challenge));
        when(academicVersions.current(challenge)).thenReturn(version);
        when(contentConfirmation.isConfirmed(challengeId)).thenReturn(true);
        when(attemptRepository.countBudgetAttempts(eq(TestOrganizations.TEST_ORGANIZATION), any(), any(), any(), any())).thenReturn(0L);

        OpeningOverrides notOpenYet = new OpeningOverrides(null, NodeCustomParameters.NONE, null,
                new AttemptAvailabilityWindow(now.plusSeconds(3600), null));
        OpeningOverrides alreadyClosed = new OpeningOverrides(null, NodeCustomParameters.NONE, null,
                new AttemptAvailabilityWindow(null, now));

        assertThatThrownBy(() -> provision(studentId, challengeId, courseId, challengeId,
                ChallengeCategory.NORMAL, captured(), notOpenYet))
                .isInstanceOf(AttemptOutsideWindowException.class);
        assertThatThrownBy(() -> provision(studentId, challengeId, courseId, challengeId,
                ChallengeCategory.NORMAL, captured(), alreadyClosed))
                .isInstanceOf(AttemptOutsideWindowException.class);
        verify(attemptRepository, never()).saveAndFlush(any());
    }

    @Test
    void roadmapWindowDoesNotShortenAnAttemptAlreadyOpen() {
        Instant now = Instant.parse("2026-10-24T12:00:00Z");
        transactions.setClock(Clock.fixed(now, ZoneOffset.UTC));
        UUID studentId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        ChallengeEntity challenge = ChallengeEntity.builder()
                .id(challengeId)
                .status(ChallengeStatus.PUBLISHED)
                .type(ChallengeType.THEORETICAL)
                .currentVersion(1)
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(challengeId)
                .versionNumber(1)
                .retries(2)
                .build();
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(challenge));
        when(academicVersions.current(challenge)).thenReturn(version);
        when(contentConfirmation.isConfirmed(challengeId)).thenReturn(true);
        when(attemptRepository.countBudgetAttempts(eq(TestOrganizations.TEST_ORGANIZATION), any(), any(), any(), any())).thenReturn(0L);
        when(attemptRepository.saveAndFlush(any(AttemptEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // The node closes in 30 minutes, but an attempt opened inside it keeps its own timer.
        OpeningOverrides window = new OpeningOverrides(null, NodeCustomParameters.NONE, null,
                new AttemptAvailabilityWindow(now.minusSeconds(60), now.plusSeconds(1800)));

        AttemptEntity saved = provision(studentId, challengeId, courseId, challengeId,
                ChallengeCategory.NORMAL, captured(), window);

        assertThat(saved.getExpiresAt()).isNull();
    }

    @Test
    @DisplayName("Provisioning practical attempts start with null started_at and PROVISIONING status until activation")
    void saveProvisioningInitializesWithNullStartedAtAndProvisioningStatus() {
        // Reproduces QA Line 27: attempt in PROVISIONING with started_at = null.
        // Verifies the lifecycle contract: resolution timer must not run while workspace is being provisioned.
        Instant now = Instant.parse("2026-10-24T12:00:00Z");
        transactions.setClock(Clock.fixed(now, ZoneOffset.UTC));
        UUID studentId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID nodeId = UUID.randomUUID();

        ChallengeEntity challenge = ChallengeEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .status(ChallengeStatus.PUBLISHED)
                .type(ChallengeType.PRACTICAL)
                .currentVersion(1)
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .challengeId(challengeId)
                .versionNumber(1)
                .timeLimitMinutes(45)
                .retries(3)
                .build();

        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(challenge));
        when(academicVersions.current(challenge)).thenReturn(version);
        when(contentConfirmation.isConfirmed(challengeId)).thenReturn(true);
        when(attemptOpeningRules.useAsyncProvisioning(ChallengeType.PRACTICAL, 45)).thenReturn(true);
        when(attemptRepository.countBudgetAttempts(eq(TestOrganizations.TEST_ORGANIZATION), any(), any(), any(), any())).thenReturn(0L);
        when(attemptRepository.saveAndFlush(any(AttemptEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        AttemptEntity provisioningAttempt = provision(
                studentId, challengeId, courseId, nodeId, ChallengeCategory.NORMAL, captured(), OpeningOverrides.NONE);

        assertThat(provisioningAttempt.getStatus()).isEqualTo(AttemptStatus.PROVISIONING);
        assertThat(provisioningAttempt.getStartedAt()).isNull();
        assertThat(provisioningAttempt.getExpiresAt()).isNull();
        assertThat(provisioningAttempt.getCountsTowardBudget()).isFalse();
        assertThat(provisioningAttempt.getTutorEnabled()).isNull();
        assertThat(provisioningAttempt.getCreatedAt()).isEqualTo(LocalDateTime.ofInstant(now, ZoneOffset.UTC));
    }

    @Test
    void freezeTutorPersistsWhenNullAndRetainsFrozenValueOnSubsequentCalls() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .status(AttemptStatus.PROVISIONING)
                .build();
        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(attemptRepository.saveAndFlush(any(AttemptEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        assertThat(transactions.freezeTutor(attemptId, true)).isTrue();
        assertThat(attempt.getTutorEnabled()).isTrue();
        assertThat(transactions.freezeTutor(attemptId, false)).isTrue();
        assertThat(attempt.getTutorEnabled()).isTrue();
        verify(attemptRepository).saveAndFlush(attempt);
        verify(courseAiClient, never()).isAiEnabled(any(), any());
    }

    @Test
    void provisioningTermsAndFreezeTutorCombineChallengeLlmAllowedAndCourseAi() {
        for (boolean challengeLlm : new boolean[] {true, false}) {
            for (boolean courseAi : new boolean[] {true, false}) {
                UUID attemptId = UUID.randomUUID();
                UUID courseId = UUID.randomUUID();
                UUID versionId = UUID.randomUUID();
                AttemptEntity attempt = AttemptEntity.builder()
                        .organizationId(TestOrganizations.TEST_ORGANIZATION)
                        .id(attemptId)
                        .courseId(courseId)
                        .challengeVersionId(versionId)
                        .category(ChallengeCategory.NORMAL)
                        .attemptNumber(1)
                        .effectiveRetries(1)
                        .status(AttemptStatus.PROVISIONING)
                        .build();
                ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                        .id(versionId)
                        .retries(1)
                        .llmAllowed(challengeLlm)
                        .build();
                when(academicVersions.pinned(attempt)).thenReturn(version);
                when(courseAiClient.isAiEnabled(courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(courseAi);
                when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
                when(attemptRepository.saveAndFlush(any(AttemptEntity.class)))
                        .thenAnswer(invocation -> invocation.getArgument(0));

                boolean expected = challengeLlm && courseAi;
                boolean termsValue = transactions.provisioningTerms(attempt).llmAllowed();
                boolean frozen = transactions.freezeTutor(attemptId, termsValue);

                assertThat(termsValue).isEqualTo(expected);
                assertThat(frozen).isEqualTo(expected);
                assertThat(attempt.getTutorEnabled()).isEqualTo(expected);
            }
        }
    }

    private AttemptEntity provision(UUID studentId, UUID challengeId, UUID courseId, UUID nodeId,
            ChallengeCategory category, RewardSnapshotCapture.CapturedParameters captured) {
        return provision(studentId, challengeId, courseId, nodeId, category, captured, OpeningOverrides.NONE);
    }

    private AttemptEntity provision(UUID studentId, UUID challengeId, UUID courseId, UUID nodeId,
            ChallengeCategory category, RewardSnapshotCapture.CapturedParameters captured, OpeningOverrides overrides) {
        return transactions.saveProvisioning(new AttemptTarget(studentId, challengeId, courseId, nodeId),
                new AttemptOpeningKind(category, false), captured, overrides, false);
    }

    private AttemptEntity provisionExam(UUID studentId, UUID challengeId, UUID courseId, UUID nodeId,
            RewardSnapshotCapture.CapturedParameters captured) {
        return transactions.saveProvisioning(new AttemptTarget(studentId, challengeId, courseId, nodeId),
                new AttemptOpeningKind(ChallengeCategory.NORMAL, true), captured, OpeningOverrides.NONE, false);
    }

    private ChallengeCategory requireRules(UUID studentId, UUID challengeId, UUID courseId,
            AttemptType gateType, AttemptType requestedType) {
        return transactions.requireOpeningRules(studentId, challengeId, courseId, gateType, requestedType,
                OpeningOverrides.NONE, new OpeningRuleContext(null, false));
    }

    private AttemptEntity activateWith(UUID attemptId, ChallengeType type, List<ReservedItem> reservedItems) {
        return transactions.activate(attemptId, type, reservedItems, null);
    }

    private AttemptEntity activateWithIds(UUID attemptId, ChallengeType type, List<UUID> reservedItemIds) {
        List<ReservedItem> items = reservedItemIds == null ? List.of() : reservedItemIds.stream()
                .map(id -> new ReservedItem(id, null))
                .toList();
        return transactions.activate(attemptId, type, items, null);
    }

    @Test
    void startRecordsStatusChange() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity provisioning = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .status(AttemptStatus.PROVISIONING)
                .build();
        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(provisioning));
        when(attemptRepository.saveAndFlush(any(AttemptEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        transactions.activate(attemptId, ChallengeType.PRACTICAL, List.of(), null);

        ArgumentCaptor<AttemptEntity> captor = ArgumentCaptor.forClass(AttemptEntity.class);
        verify(statusEvents).recordStatusChange(captor.capture(), eq(ChallengeType.PRACTICAL));
        assertThat(captor.getValue().getStatus()).isEqualTo(AttemptStatus.STARTED);
    }

    @Test
    void startAlreadyStartedReturnsEarlyWithoutRecordingStatusChange() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity started = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .status(AttemptStatus.STARTED)
                .build();
        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(started));

        AttemptEntity result = transactions.activate(attemptId, ChallengeType.PRACTICAL, List.of(), null);

        assertThat(result).isSameAs(started);
        verify(statusEvents, never()).recordStatusChange(any(), any());
    }
}
