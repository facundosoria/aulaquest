package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalItemDeliveryStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DataJpaTest
@DisplayName("GoalContributionRepository @DataJpaTest tests")
class GoalContributionRepositoryTest {

    private static final Long GOAL_ID_A = 100L;
    private static final Long GOAL_ID_B = 200L;
    private static final String STUDENT_ID_A = "STUDENT_501";
    private static final String STUDENT_ID_B = "STUDENT_502";

    @Autowired
    private GoalContributionRepository contributionRepository;

    @Autowired
    private GoalRepository goalRepository;

    @Autowired
    private TestEntityManager entityManager;

    private GoalContributionEntity buildContribution(
            Long goalId,
            String studentId,
            String holdId,
            GoalContributionStatus status,
            BigDecimal confirmedAmount,
            BigDecimal pendingAmount) {
        return GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(goalId)
                .studentId(studentId)
                .holdId(holdId)
                .confirmedAmount(confirmedAmount)
                .pendingAmount(pendingAmount)
                .status(status)
                .itemStatus(GoalItemDeliveryStatus.PENDING)
                .build();
    }

    private GoalEntity buildGoal(String courseId, UUID goalRef) {
        return GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(courseId)
                .professorId("PROF_101")
                .goalRef(goalRef)
                .title("Meta colectiva para tests de join")
                .benefitType(GoalBenefitType.ITEM)
                .targetAmount(new BigDecimal("1000.00"))
                .committedAmount(new BigDecimal("0.00"))
                .confirmedAmount(new BigDecimal("0.00"))
                .contributionMode(GoalContributionMode.FREE)
                .onFailure(GoalFailurePolicy.REFUND)
                .closesAt(LocalDateTime.of(2026, 12, 31, 23, 59))
                .status(GoalStatus.OPEN)
                .deleted(false)
                .build();
    }

    @Test
    @DisplayName("saveAndFlush persists and rehydrates every field, including nullable holdId")
    void saveAndFlush_shouldPersistAndRehydrateEveryField() {
        GoalContributionEntity saved = contributionRepository.saveAndFlush(
                buildContribution(GOAL_ID_A, STUDENT_ID_A, null,
                        GoalContributionStatus.HOLD_REQUESTED,
                        BigDecimal.ZERO, new BigDecimal("150.00")));
        entityManager.clear();

        GoalContributionEntity reloaded = contributionRepository.findById(saved.getId()).orElseThrow();
        assertNotNull(reloaded.getId());
        assertEquals(GOAL_ID_A, reloaded.getGoalId());
        assertEquals(STUDENT_ID_A, reloaded.getStudentId());
        assertNull(reloaded.getHoldId());
        assertEquals(new BigDecimal("0.00"), reloaded.getConfirmedAmount());
        assertEquals(new BigDecimal("150.00"), reloaded.getPendingAmount());
        assertEquals(GoalContributionStatus.HOLD_REQUESTED, reloaded.getStatus());
        assertEquals(GoalItemDeliveryStatus.PENDING, reloaded.getItemStatus());
        assertEquals(0L, reloaded.getVersion());
        assertNotNull(reloaded.getCreatedAt());
        assertNotNull(reloaded.getUpdatedAt());
    }

    @Test
    @DisplayName("CA3: duplicate (goal_id, student_id) is rejected by uk_goal_contribution_goal_student")
    void saveAndFlush_shouldThrowDataIntegrityViolation_whenGoalAndStudentPairIsDuplicated() {
        contributionRepository.saveAndFlush(
                buildContribution(GOAL_ID_A, STUDENT_ID_A, "hold-1",
                        GoalContributionStatus.HELD,
                        new BigDecimal("100.00"), BigDecimal.ZERO));

        GoalContributionEntity duplicate = buildContribution(
                GOAL_ID_A, STUDENT_ID_A, "hold-2",
                GoalContributionStatus.HOLD_REQUESTED,
                BigDecimal.ZERO, new BigDecimal("50.00"));

        assertThrows(DataIntegrityViolationException.class,
                () -> contributionRepository.saveAndFlush(duplicate));
    }

    @Test
    @DisplayName("CA3: same student in another goal or another student in same goal succeeds")
    void saveAndFlush_shouldSucceed_whenGoalOrStudentDiffers() {
        GoalContributionEntity first = contributionRepository.saveAndFlush(
                buildContribution(GOAL_ID_A, STUDENT_ID_A, "hold-a1",
                        GoalContributionStatus.HELD,
                        new BigDecimal("100.00"), BigDecimal.ZERO));
        GoalContributionEntity sameGoalOtherStudent = contributionRepository.saveAndFlush(
                buildContribution(GOAL_ID_A, STUDENT_ID_B, "hold-a2",
                        GoalContributionStatus.HELD,
                        new BigDecimal("200.00"), BigDecimal.ZERO));
        GoalContributionEntity otherGoalSameStudent = contributionRepository.saveAndFlush(
                buildContribution(GOAL_ID_B, STUDENT_ID_A, "hold-b1",
                        GoalContributionStatus.HELD,
                        new BigDecimal("150.00"), BigDecimal.ZERO));

        assertNotNull(first.getId());
        assertNotNull(sameGoalOtherStudent.getId());
        assertNotNull(otherGoalSameStudent.getId());
    }

    @Test
    @DisplayName("findByGoalIdAndStudentId returns matching row and empty when goal or student differs")
    void findByGoalIdAndStudentId_shouldReturnMatchingContributionOrEmpty() {
        GoalContributionEntity saved = contributionRepository.saveAndFlush(
                buildContribution(GOAL_ID_A, STUDENT_ID_A, "hold-10",
                        GoalContributionStatus.HELD,
                        new BigDecimal("100.00"), BigDecimal.ZERO));

        Optional<GoalContributionEntity> found =
                contributionRepository.findByOrganizationIdAndGoalIdAndStudentId(TestOrganizations.ORG_A, GOAL_ID_A, STUDENT_ID_A);
        assertTrue(found.isPresent());
        assertEquals(saved.getId(), found.get().getId());

        assertTrue(contributionRepository.findByOrganizationIdAndGoalIdAndStudentId(TestOrganizations.ORG_A, GOAL_ID_B, STUDENT_ID_A).isEmpty());
        assertTrue(contributionRepository.findByOrganizationIdAndGoalIdAndStudentId(TestOrganizations.ORG_A, GOAL_ID_A, STUDENT_ID_B).isEmpty());
        assertTrue(contributionRepository.findByOrganizationIdAndGoalIdAndStudentId(TestOrganizations.ORG_A, 99999L, "NOBODY").isEmpty());
    }

    @Test
    @DisplayName("findByHoldId returns matching contribution and empty when holdId is unknown")
    void findByHoldId_shouldReturnMatchingContributionOrEmpty() {
        GoalContributionEntity saved = contributionRepository.saveAndFlush(
                buildContribution(GOAL_ID_A, STUDENT_ID_A, "hold-xyz-789",
                        GoalContributionStatus.HELD,
                        new BigDecimal("250.00"), BigDecimal.ZERO));

        Optional<GoalContributionEntity> found = contributionRepository.findByHoldId("hold-xyz-789");
        assertTrue(found.isPresent());
        assertEquals(saved.getId(), found.get().getId());

        assertTrue(contributionRepository.findByHoldId("unknown-hold-id").isEmpty());
    }

    @Test
    @DisplayName("findByGoalIdAndStatus returns only contributions matching the exact status")
    void findByGoalIdAndStatus_shouldFilterByExactStatus() {
        GoalContributionEntity held = contributionRepository.saveAndFlush(
                buildContribution(GOAL_ID_A, STUDENT_ID_A, "hold-1",
                        GoalContributionStatus.HELD,
                        new BigDecimal("100.00"), BigDecimal.ZERO));
        contributionRepository.saveAndFlush(
                buildContribution(GOAL_ID_A, STUDENT_ID_B, "hold-2",
                        GoalContributionStatus.INCREASE_REQUESTED,
                        new BigDecimal("100.00"), new BigDecimal("50.00")));
        contributionRepository.saveAndFlush(
                buildContribution(GOAL_ID_B, "STUDENT_503", "hold-3",
                        GoalContributionStatus.HELD,
                        new BigDecimal("80.00"), BigDecimal.ZERO));

        List<GoalContributionEntity> result =
                contributionRepository.findByGoalIdAndStatus(GOAL_ID_A, GoalContributionStatus.HELD);

        assertEquals(1, result.size());
        assertEquals(held.getId(), result.get(0).getId());
    }

    @Test
    @DisplayName("findByGoalIdAndStatusIn returns only contributions matching the requested statuses")
    void findByGoalIdAndStatusIn_shouldFilterByGoalAndStatuses() {
        GoalContributionEntity held = contributionRepository.saveAndFlush(
                buildContribution(GOAL_ID_A, STUDENT_ID_A, "hold-1",
                        GoalContributionStatus.HELD,
                        new BigDecimal("100.00"), BigDecimal.ZERO));
        GoalContributionEntity increasing = contributionRepository.saveAndFlush(
                buildContribution(GOAL_ID_A, STUDENT_ID_B, "hold-2",
                        GoalContributionStatus.INCREASE_REQUESTED,
                        new BigDecimal("100.00"), new BigDecimal("50.00")));
        contributionRepository.saveAndFlush(
                buildContribution(GOAL_ID_A, "STUDENT_503", null,
                        GoalContributionStatus.REJECTED,
                        BigDecimal.ZERO, BigDecimal.ZERO));
        contributionRepository.saveAndFlush(
                buildContribution(GOAL_ID_B, STUDENT_ID_A, "hold-3",
                        GoalContributionStatus.HELD,
                        new BigDecimal("300.00"), BigDecimal.ZERO));

        List<GoalContributionEntity> activeHolds = contributionRepository.findByGoalIdAndStatusIn(
                GOAL_ID_A,
                EnumSet.of(GoalContributionStatus.HELD, GoalContributionStatus.INCREASE_REQUESTED));

        assertEquals(List.of(held.getId(), increasing.getId()),
                activeHolds.stream().map(GoalContributionEntity::getId).toList());

        List<GoalContributionEntity> charged = contributionRepository.findByGoalIdAndStatusIn(
                GOAL_ID_A,
                EnumSet.of(GoalContributionStatus.CHARGED));
        assertTrue(charged.isEmpty());
    }

    @Test
    @DisplayName("findByGoalRefAndStudentId performs JPQL join and finds contribution by goalRef")
    void findByGoalRefAndStudentId_shouldJoinAndFilterByGoalRefAndStudent() {
        UUID targetRef = UUID.randomUUID();
        UUID otherRef = UUID.randomUUID();

        GoalEntity goal1 = goalRepository.saveAndFlush(buildGoal("COURSE_JOIN_1", targetRef));
        GoalEntity goal2 = goalRepository.saveAndFlush(buildGoal("COURSE_JOIN_2", otherRef));

        GoalContributionEntity targetContribution = contributionRepository.saveAndFlush(
                buildContribution(goal1.getId(), STUDENT_ID_A, "hold-t1",
                        GoalContributionStatus.HELD,
                        new BigDecimal("100.00"), BigDecimal.ZERO));
        contributionRepository.saveAndFlush(
                buildContribution(goal1.getId(), STUDENT_ID_B, "hold-t2",
                        GoalContributionStatus.HELD,
                        new BigDecimal("50.00"), BigDecimal.ZERO));
        contributionRepository.saveAndFlush(
                buildContribution(goal2.getId(), STUDENT_ID_A, "hold-t3",
                        GoalContributionStatus.HELD,
                        new BigDecimal("120.00"), BigDecimal.ZERO));

        Optional<GoalContributionEntity> found =
                contributionRepository.findByGoalRefAndStudentId(targetRef, STUDENT_ID_A);

        assertTrue(found.isPresent());
        assertEquals(targetContribution.getId(), found.get().getId());
        assertEquals(goal1.getId(), found.get().getGoalId());
        assertEquals(STUDENT_ID_A, found.get().getStudentId());

        assertTrue(contributionRepository.findByGoalRefAndStudentId(
                UUID.randomUUID(), STUDENT_ID_A).isEmpty());
        assertTrue(contributionRepository.findByGoalRefAndStudentId(
                targetRef, "UNKNOWN_STUDENT").isEmpty());
    }

    @Test
    @DisplayName("findByItemStatusAndItemRequestedAtBefore filters by item status and cutoff timestamp")
    void findByItemStatusAndItemRequestedAtBefore_shouldFilterByStatusAndCutoff() {
        LocalDateTime baseTime = LocalDateTime.of(2026, 6, 1, 12, 0);
        LocalDateTime threshold = baseTime.minusMinutes(10);

        GoalContributionEntity timedOut = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(GOAL_ID_A)
                .studentId(STUDENT_ID_A)
                .status(GoalContributionStatus.CHARGED)
                .itemStatus(GoalItemDeliveryStatus.ITEM_REQUESTED)
                .itemRequestedAt(baseTime.minusMinutes(15))
                .confirmedAmount(new BigDecimal("100.00"))
                .pendingAmount(BigDecimal.ZERO)
                .build();
        contributionRepository.saveAndFlush(timedOut);

        GoalContributionEntity notTimedOut = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(GOAL_ID_A)
                .studentId(STUDENT_ID_B)
                .status(GoalContributionStatus.CHARGED)
                .itemStatus(GoalItemDeliveryStatus.ITEM_REQUESTED)
                .itemRequestedAt(baseTime.minusMinutes(5))
                .confirmedAmount(new BigDecimal("100.00"))
                .pendingAmount(BigDecimal.ZERO)
                .build();
        contributionRepository.saveAndFlush(notTimedOut);

        GoalContributionEntity differentStatus = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(GOAL_ID_B)
                .studentId(STUDENT_ID_A)
                .status(GoalContributionStatus.CHARGED)
                .itemStatus(GoalItemDeliveryStatus.PENDING)
                .itemRequestedAt(baseTime.minusMinutes(20))
                .confirmedAmount(new BigDecimal("100.00"))
                .pendingAmount(BigDecimal.ZERO)
                .build();
        contributionRepository.saveAndFlush(differentStatus);

        List<GoalContributionEntity> result =
                contributionRepository.findByItemStatusAndItemRequestedAtBefore(
                        GoalItemDeliveryStatus.ITEM_REQUESTED, threshold, Limit.of(10));

        assertEquals(1, result.size());
        assertEquals(timedOut.getId(), result.get(0).getId());
    }

    @Test
    @DisplayName("@Version on GoalContributionEntity increments on update and rejects stale detached write")
    void version_shouldIncrementAndRejectStaleDetachedWrite() {
        GoalContributionEntity saved = contributionRepository.saveAndFlush(
                buildContribution(GOAL_ID_A, STUDENT_ID_A, null,
                        GoalContributionStatus.HOLD_REQUESTED,
                        BigDecimal.ZERO, new BigDecimal("100.00")));
        assertEquals(0L, saved.getVersion());

        saved.applyHeld("hold-granted-1", new BigDecimal("100.00"));
        GoalContributionEntity updated = contributionRepository.saveAndFlush(saved);
        assertEquals(1L, updated.getVersion());

        entityManager.clear();
        GoalContributionEntity copyA = contributionRepository.findById(updated.getId()).orElseThrow();
        entityManager.clear();
        GoalContributionEntity copyB = contributionRepository.findById(updated.getId()).orElseThrow();
        entityManager.clear();

        copyA.requestIncrease(new BigDecimal("50.00"));
        contributionRepository.saveAndFlush(copyA);

        copyB.markReleased();
        assertThrows(ObjectOptimisticLockingFailureException.class,
                () -> contributionRepository.saveAndFlush(copyB));
    }
}
