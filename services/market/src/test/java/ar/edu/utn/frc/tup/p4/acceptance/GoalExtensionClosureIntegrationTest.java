package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.dtos.goals.GoalUpdateRequestDto;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.job.GoalClosureJob;
import ar.edu.utn.frc.tup.p4.listeners.GoalHoldExpiryExtensionHandler;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldReleaseReason;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalItemDeliveryStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.services.GoalClosureService;
import ar.edu.utn.frc.tup.p4.services.GoalManageService;
import ar.edu.utn.frc.tup.p4.services.GoalRecoveryService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.when;

/**
 * End-to-end integration test with controlled clock and mock bank verifying
 * the complete closes_at extension and closure coordination lifecycle
 * (US-9477 T03 / Task-9553, CA3):
 * <ul>
 *     <li>Extension pending -> closure job tick -> does not close.</li>
 *     <li>Extension timeout expired -> closure job tick -> discards pending, closes with original closes_at, releases holds.</li>
 *     <li>Confirmed extension before closure -> new closes_at, closure job tick -> does not close.</li>
 * </ul>
 */
@DisplayName("US-9477 T03: test de integración de ciclo completo (extensión, reloj controlado y cierre)")
@SuppressWarnings({"PMD.ExcessiveImports", "PMD.AvoidDuplicateLiterals"})
class GoalExtensionClosureIntegrationTest extends GoalContributionAcceptanceSupport {

    private static final String COURSE_ID = "COURSE_G11_EXT_CLOSURE";
    private static final String PROFESSOR_ID = "PROF_G11_EXT_CLOSURE";
    private static final String HOLD_RELEASE_REQUESTED = "HOLD_RELEASE_REQUESTED";
    private static final long INITIAL_BALANCE = 1000L;
    private static final Instant T0 = Instant.parse("2026-10-17T12:00:00Z");

    @MockitoBean
    private Clock clock;

    @MockitoSpyBean
    private GoalHoldExpiryExtensionHandler goalHoldExpiryExtensionHandler;

    @Autowired
    private GoalClosureService goalClosureService;

    @Autowired
    private GoalRecoveryService goalRecoveryService;

    @Autowired
    private GoalManageService goalManageService;

    private GoalClosureJob goalClosureJob;

    @BeforeEach
    void setUpClockAndJob() {
        when(clock.instant()).thenReturn(T0);
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        goalClosureJob = new GoalClosureJob(goalClosureService, goalRecoveryService);
    }

    private Long createGoal(LocalDateTime closesAt, GoalFailurePolicy failurePolicy) {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .professorId(PROFESSOR_ID)
                .goalRef(UUID.randomUUID())
                .title("Meta colectiva extensión y cierre")
                .benefitType(GoalBenefitType.EXTERNAL)
                .externalBenefitTitle("Beneficio externo")
                .targetAmount(BigDecimal.valueOf(500))
                .committedAmount(BigDecimal.valueOf(100))
                .confirmedAmount(BigDecimal.valueOf(100))
                .contributorsCount(1)
                .contributionMode(GoalContributionMode.FREE)
                .onFailure(failurePolicy)
                .closesAt(closesAt)
                .status(GoalStatus.OPEN)
                .deleted(false)
                .build();
        Long id = goalRepository.save(goal).getId();
        goalIds.add(id);
        return id;
    }

    private GoalContributionEntity seedHeldContribution(Long goalId, String studentId,
                                                        long amount, String holdId) {
        mockBankBalances.setBalance(studentId, COURSE_ID, BigDecimal.valueOf(INITIAL_BALANCE));
        assertThat(mockBankBalances.tryReserve(holdId, studentId, COURSE_ID, BigDecimal.valueOf(amount)))
                .as("the bank grants the hold").isTrue();
        assertBalance(studentId, INITIAL_BALANCE - amount);
        return goalContributionRepository.save(GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(goalId)
                .studentId(studentId)
                .holdId(holdId)
                .confirmedAmount(BigDecimal.valueOf(amount))
                .pendingAmount(BigDecimal.ZERO)
                .status(GoalContributionStatus.HELD)
                .itemStatus(GoalItemDeliveryStatus.NOT_APPLICABLE)
                .build());
    }

    private void assertBalance(String studentId, long expected) {
        assertThat(mockBankBalances.balanceOf(studentId, COURSE_ID)).as("balance of " + studentId)
                .hasValueSatisfying(balance -> assertThat(balance).isEqualByComparingTo(BigDecimal.valueOf(expected)));
    }

    @Test
    @DisplayName("Ciclo completo: extensión pendiente -> tick no cierra -> timeout vencido -> tick cierra y libera aportes")
    void fullCycle_pendingExtensionPreventsClosure_untilTimeoutExpiresAndReleasesHolds() {
        LocalDateTime originalClosesAt = LocalDateTime.ofInstant(T0.plus(Duration.ofMinutes(5)), ZoneOffset.UTC);
        Long goalId = createGoal(originalClosesAt, GoalFailurePolicy.REFUND);

        String student = newStudent();
        String holdId = "hld-ext-" + UUID.randomUUID();
        GoalContributionEntity contribution = seedHeldContribution(goalId, student, 100, holdId);

        // 1. Profesor solicita extensión de 5m a 30m (timeout de 10m vence en T0 + 10m)
        GoalEntity goal = goalRepository.findById(goalId).orElseThrow();
        LocalDateTime requestedNewClosesAt = LocalDateTime.ofInstant(T0.plus(Duration.ofMinutes(30)), ZoneOffset.UTC);
        LocalDateTime requestedAt = LocalDateTime.ofInstant(T0, ZoneOffset.UTC);
        goal.requestClosesAtExtension(requestedNewClosesAt, requestedAt);
        goalRepository.saveAndFlush(goal);

        // 2. Tick en T0 + 6m: original closes_at vencido, pero timeout pendiente sigue activo (vence en T0 + 10m)
        when(clock.instant()).thenReturn(T0.plus(Duration.ofMinutes(6)));
        goalClosureJob.closeOverdueGoals();

        GoalEntity goalAfterTick1 = goalRepository.findById(goalId).orElseThrow();
        assertThat(goalAfterTick1.getStatus()).isEqualTo(GoalStatus.OPEN);
        assertThat(goalAfterTick1.getPendingClosesAt()).isEqualTo(requestedNewClosesAt);
        assertBalance(student, INITIAL_BALANCE - 100);

        // 3. Tick en T0 + 11m: timeout de extensión vencido -> descarta extensión pendiente y cierra con fecha original
        when(clock.instant()).thenReturn(T0.plus(Duration.ofMinutes(11)));
        goalClosureJob.closeOverdueGoals();

        GoalEntity goalAfterTick2 = goalRepository.findById(goalId).orElseThrow();
        assertThat(goalAfterTick2.getStatus()).isEqualTo(GoalStatus.FAILED);
        assertThat(goalAfterTick2.getPendingClosesAt()).isNull();
        assertThat(goalAfterTick2.getClosesAt()).isEqualTo(originalClosesAt);

        // Verifica emisión de comando de release y reembolso en el banco mock
        List<OutboxEventEntity> releaseCommands = outboxEventRepository.findAll().stream()
                .filter(row -> OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION.equals(row.getAggregateType())
                        && contribution.getId().equals(row.getAggregateId())
                        && HOLD_RELEASE_REQUESTED.equals(row.getEventType()))
                .toList();
        assertThat(releaseCommands).hasSize(1);
        assertThat(releaseCommands.get(0).getPayload())
                .contains(BankHoldReleaseReason.COLLECTIVE_GOAL_NOT_REACHED.name());

        awaitStatus(contribution.getId(), GoalContributionStatus.RELEASED);
        assertBalance(student, INITIAL_BALANCE);
        assertThat(mockBankBalances.amountOf(holdId)).isEmpty();
    }

    @Test
    @DisplayName("Extensión confirmada antes del cierre: meta actualiza closes_at a futuro y no se cierra")
    void extensionConfirmedBeforeClosure_updatesClosesAtAndPreventsClosure() {
        LocalDateTime originalClosesAt = LocalDateTime.ofInstant(T0.plus(Duration.ofMinutes(5)), ZoneOffset.UTC);
        Long goalId = createGoal(originalClosesAt, GoalFailurePolicy.REFUND);

        String student = newStudent();
        String holdId = "hld-ext-conf-" + UUID.randomUUID();
        seedHeldContribution(goalId, student, 100, holdId);

        // 1. Profesor solicita extensión
        GoalEntity goal = goalRepository.findById(goalId).orElseThrow();
        LocalDateTime requestedNewClosesAt = LocalDateTime.ofInstant(T0.plus(Duration.ofMinutes(30)), ZoneOffset.UTC);
        LocalDateTime requestedAt = LocalDateTime.ofInstant(T0, ZoneOffset.UTC);
        goal.requestClosesAtExtension(requestedNewClosesAt, requestedAt);
        goal = goalRepository.saveAndFlush(goal);

        // 2. Respuesta de Accounting confirmando la extensión llega antes del vencimiento
        goal.applyPendingClosesAt();
        goal = goalRepository.saveAndFlush(goal);

        // 3. Tick en T0 + 6m: la meta tiene nuevo closes_at en T0 + 30m, no está vencida
        when(clock.instant()).thenReturn(T0.plus(Duration.ofMinutes(6)));
        goalClosureJob.closeOverdueGoals();

        GoalEntity goalAfterTick = goalRepository.findById(goalId).orElseThrow();
        assertThat(goalAfterTick.getStatus()).isEqualTo(GoalStatus.OPEN);
        assertThat(goalAfterTick.getClosesAt()).isEqualTo(requestedNewClosesAt);
        assertThat(goalAfterTick.getPendingClosesAt()).isNull();
        assertBalance(student, INITIAL_BALANCE - 100);
    }

    @Test
    @DisplayName("Zona no UTC (America/Argentina/Buenos_Aires): guarda requested_at en UTC y evalúa timeout")
    void nonUtcClock_requestedAtSavedInUtc_andEvaluatesTimeoutCorrectly() {
        ZoneId artZone = ZoneId.of("America/Argentina/Buenos_Aires");
        when(clock.instant()).thenReturn(T0);
        when(clock.getZone()).thenReturn(artZone);

        LocalDateTime originalClosesAt = LocalDateTime.ofInstant(T0.plus(Duration.ofMinutes(5)), ZoneOffset.UTC);
        Long goalId = createGoal(originalClosesAt, GoalFailurePolicy.REFUND);

        String student = newStudent();
        String holdId = "hld-art-" + UUID.randomUUID();
        GoalContributionEntity contribution = seedHeldContribution(goalId, student, 100, holdId);

        // 1. Solicitud de extensión vía GoalManageService (a las 12:00Z = 09:00 ART)
        LocalDateTime requestedNewClosesAt = LocalDateTime.ofInstant(T0.plus(Duration.ofMinutes(30)), ZoneOffset.UTC);
        GoalUpdateRequestDto updateDto = GoalUpdateRequestDto.builder()
                .closesAt(requestedNewClosesAt)
                .build();
        // Simula que la respuesta de Accounting queda pendiente (no llega de inmediato)
        doNothing().when(goalHoldExpiryExtensionHandler).applyExtended(any(), any());
        goalManageService.update(TestOrganizations.ORG_A, COURSE_ID, goalId, updateDto);

        // Verifica que pending_closes_at_requested_at se guardó en UTC (12:00, NO 09:00)
        GoalEntity goalAfterRequest = goalRepository.findById(goalId).orElseThrow();
        assertThat(goalAfterRequest.getPendingClosesAt()).isEqualTo(requestedNewClosesAt);
        assertThat(goalAfterRequest.getPendingClosesAtRequestedAt())
                .isEqualTo(LocalDateTime.ofInstant(T0, ZoneOffset.UTC));

        // 2. Tick en T0 + 6m: timeout pendiente sigue activo hasta 12:10Z -> no cierra
        when(clock.instant()).thenReturn(T0.plus(Duration.ofMinutes(6)));
        goalClosureJob.closeOverdueGoals();

        GoalEntity goalAfterTick1 = goalRepository.findById(goalId).orElseThrow();
        assertThat(goalAfterTick1.getStatus()).isEqualTo(GoalStatus.OPEN);
        assertThat(goalAfterTick1.getPendingClosesAt()).isEqualTo(requestedNewClosesAt);

        // 3. Tick en T0 + 11m: timeout de 10m expiró -> cierra con fecha original
        when(clock.instant()).thenReturn(T0.plus(Duration.ofMinutes(11)));
        goalClosureJob.closeOverdueGoals();

        GoalEntity goalAfterTick2 = goalRepository.findById(goalId).orElseThrow();
        assertThat(goalAfterTick2.getStatus()).isEqualTo(GoalStatus.FAILED);
        assertThat(goalAfterTick2.getPendingClosesAt()).isNull();
        assertThat(goalAfterTick2.getClosesAt()).isEqualTo(originalClosesAt);
        awaitStatus(contribution.getId(), GoalContributionStatus.RELEASED);
        assertBalance(student, INITIAL_BALANCE);
    }
}
