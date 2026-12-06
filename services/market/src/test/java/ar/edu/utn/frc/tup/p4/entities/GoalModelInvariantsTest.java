package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalItemDeliveryStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Property-style tests over boundary values (0, 1, equal, off-by-one) for
 * collective goal and contribution amounts, verifying in-memory invariant
 * guards and JPA lifecycle rejection on {@code prePersist} and
 * {@code preUpdate} (US-9464 T06 / Task-9490, CA5).
 */
@DataJpaTest
@DisplayName("Goal model invariants and boundary validation (US-9464 T06 / CA5)")
class GoalModelInvariantsTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String PROFESSOR_ID = "PROF_2026";
    private static final LocalDateTime CLOSES_AT = LocalDateTime.of(2026, 12, 31, 23, 59);

    @Autowired
    private GoalRepository goalRepository;

    @Autowired
    private GoalContributionRepository contributionRepository;

    @Autowired
    private TestEntityManager entityManager;

    private static BigDecimal bd(long val) {
        return BigDecimal.valueOf(val).setScale(GoalEntity.PRICE_SCALE, RoundingMode.HALF_UP);
    }

    private GoalEntity buildValidGoal(BigDecimal confirmed, BigDecimal committed, BigDecimal target) {
        return GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .professorId(PROFESSOR_ID)
                .title("Meta colectiva invariantes")
                .description("Test de invariantes CA5")
                .benefitType(GoalBenefitType.ITEM)
                .itemType(ItemType.SHIELD)
                .itemName("Escudo test")
                .targetAmount(target)
                .committedAmount(committed)
                .confirmedAmount(confirmed)
                .contributorsCount(0)
                .contributionMode(GoalContributionMode.FREE)
                .onFailure(GoalFailurePolicy.REFUND)
                .closesAt(CLOSES_AT)
                .status(GoalStatus.OPEN)
                .deleted(false)
                .build();
    }

    private GoalContributionEntity buildValidContribution(
            Long goalId, String studentId, BigDecimal confirmed, BigDecimal pending) {
        return GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(goalId)
                .studentId(studentId)
                .confirmedAmount(confirmed)
                .pendingAmount(pending)
                .status(GoalContributionStatus.HOLD_REQUESTED)
                .itemStatus(GoalItemDeliveryStatus.PENDING)
                .build();
    }

    static Stream<Arguments> goalAmountBoundaryTriplets() {
        return Stream.of(
                // Valid boundary values (0, 1, equal)
                Arguments.of(0L, 0L, 0L, true),
                Arguments.of(0L, 0L, 1L, true),
                Arguments.of(0L, 1L, 1L, true),
                Arguments.of(1L, 1L, 1L, true),
                Arguments.of(0L, 100L, 200L, true),
                Arguments.of(100L, 100L, 200L, true),
                Arguments.of(200L, 200L, 200L, true),
                Arguments.of(0L, 0L, 1000L, true),

                // Off-by-one negative violations
                Arguments.of(-1L, 0L, 0L, false),
                Arguments.of(0L, -1L, 0L, false),
                Arguments.of(0L, 0L, -1L, false),

                // Off-by-one ordering violations (confirmed > committed)
                Arguments.of(1L, 0L, 0L, false),
                Arguments.of(1L, 0L, 1L, false),
                Arguments.of(101L, 100L, 200L, false),

                // Off-by-one ordering violations (committed > target)
                Arguments.of(0L, 2L, 1L, false),
                Arguments.of(50L, 101L, 100L, false),
                Arguments.of(101L, 101L, 100L, false),

                // Null values
                Arguments.of(null, 0L, 100L, false),
                Arguments.of(0L, null, 100L, false),
                Arguments.of(0L, 0L, null, false)
        );
    }

    @ParameterizedTest(name = "Goal amounts ({0}, {1}, {2}) valid={3}")
    @MethodSource("goalAmountBoundaryTriplets")
    void updateAmounts_shouldValidateBoundaryTriplets(
            Long confirmed, Long committed, Long target, boolean valid) {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .confirmedAmount(bd(10))
                .committedAmount(bd(20))
                .targetAmount(bd(50))
                .build();

        BigDecimal conf = confirmed != null ? bd(confirmed) : null;
        BigDecimal comm = committed != null ? bd(committed) : null;
        BigDecimal targ = target != null ? bd(target) : null;

        if (valid) {
            goal.updateAmounts(conf, comm, targ);
            assertEquals(conf, goal.getConfirmedAmount());
            assertEquals(comm, goal.getCommittedAmount());
            assertEquals(targ, goal.getTargetAmount());
            goal.validateAmountInvariants();
        } else {
            assertThrows(IllegalArgumentException.class,
                    () -> goal.updateAmounts(conf, comm, targ));
            // Prior values preserved
            assertEquals(bd(10), goal.getConfirmedAmount());
            assertEquals(bd(20), goal.getCommittedAmount());
            assertEquals(bd(50), goal.getTargetAmount());
        }
    }

    @Test
    @DisplayName("setTargetAmount boundary testing: equal, off-by-one, zero, and negative")
    void setTargetAmount_shouldEnforceBoundaryRules() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .confirmedAmount(bd(80))
                .committedAmount(bd(100))
                .targetAmount(bd(200))
                .build();

        // Equal to committed: allowed
        goal.setTargetAmount(bd(100));
        assertEquals(bd(100), goal.getTargetAmount());

        // Above committed: allowed
        goal.setTargetAmount(bd(101));
        assertEquals(bd(101), goal.getTargetAmount());

        // Off-by-one below committed (99 < 100): rejected
        assertThrows(IllegalArgumentException.class, () -> goal.setTargetAmount(bd(99)));
        assertEquals(bd(101), goal.getTargetAmount());

        // Negative: rejected
        assertThrows(IllegalArgumentException.class, () -> goal.setTargetAmount(bd(-1)));

        // When committed is null, confirmed enforces bound
        GoalEntity onlyConfirmed = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .confirmedAmount(bd(50))
                .build();
        onlyConfirmed.setTargetAmount(bd(50));
        assertEquals(bd(50), onlyConfirmed.getTargetAmount());
        assertThrows(IllegalArgumentException.class, () -> onlyConfirmed.setTargetAmount(bd(49)));
    }

    @Test
    @DisplayName("setCommittedAmount boundary testing: equal to confirmed/target, off-by-one, and negative")
    void setCommittedAmount_shouldEnforceBoundaryRules() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .confirmedAmount(bd(50))
                .committedAmount(bd(75))
                .targetAmount(bd(100))
                .build();

        // Equal to confirmed: allowed
        goal.setCommittedAmount(bd(50));
        assertEquals(bd(50), goal.getCommittedAmount());

        // Equal to target: allowed
        goal.setCommittedAmount(bd(100));
        assertEquals(bd(100), goal.getCommittedAmount());

        // Off-by-one below confirmed (49 < 50): rejected
        assertThrows(IllegalArgumentException.class, () -> goal.setCommittedAmount(bd(49)));

        // Off-by-one above target (101 > 100): rejected
        assertThrows(IllegalArgumentException.class, () -> goal.setCommittedAmount(bd(101)));

        // Negative: rejected
        assertThrows(IllegalArgumentException.class, () -> goal.setCommittedAmount(bd(-1)));
        assertEquals(bd(100), goal.getCommittedAmount());
    }

    @Test
    @DisplayName("setConfirmedAmount boundary testing: zero, equal to committed, off-by-one, and negative")
    void setConfirmedAmount_shouldEnforceBoundaryRules() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .confirmedAmount(bd(20))
                .committedAmount(bd(80))
                .targetAmount(bd(100))
                .build();

        // Zero: allowed
        goal.setConfirmedAmount(bd(0));
        assertEquals(bd(0), goal.getConfirmedAmount());

        // Equal to committed: allowed
        goal.setConfirmedAmount(bd(80));
        assertEquals(bd(80), goal.getConfirmedAmount());

        // Off-by-one above committed (81 > 80): rejected
        assertThrows(IllegalArgumentException.class, () -> goal.setConfirmedAmount(bd(81)));

        // Negative: rejected
        assertThrows(IllegalArgumentException.class, () -> goal.setConfirmedAmount(bd(-1)));
        assertEquals(bd(80), goal.getConfirmedAmount());
    }

    @Test
    @DisplayName("GoalEntity commit, uncommit, confirm, unconfirm amount domain methods")
    void goalEntity_commitUncommitConfirmUnconfirm_domainMethods() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .confirmedAmount(bd(0))
                .committedAmount(bd(0))
                .targetAmount(bd(100))
                .contributorsCount(0)
                .build();

        // commit 50
        goal.commit(bd(50));
        assertEquals(bd(50), goal.getCommittedAmount());

        // commit another 60 exceeds target (50 + 60 = 110 > 100) -> rejected
        assertThrows(IllegalArgumentException.class, () -> goal.commit(bd(60)));
        assertEquals(bd(50), goal.getCommittedAmount());

        // uncommit 20 -> 30
        goal.uncommit(bd(20));
        assertEquals(bd(30), goal.getCommittedAmount());

        // confirm 20 (first of student) -> confirmed=20, contributorsCount=1
        goal.confirm(bd(20), true);
        assertEquals(bd(20), goal.getConfirmedAmount());
        assertEquals(1, goal.getContributorsCount());

        // uncommit 15 (30 - 15 = 15 < confirmed 20) -> rejected
        assertThrows(IllegalArgumentException.class, () -> goal.uncommit(bd(15)));

        // confirm another 10 (not first) -> confirmed=30, contributorsCount=1
        goal.confirm(bd(10), false);
        assertEquals(bd(30), goal.getConfirmedAmount());
        assertEquals(1, goal.getContributorsCount());

        // unconfirm 10 (not last) -> confirmed=20, contributorsCount=1
        goal.unconfirm(bd(10), false);
        assertEquals(bd(20), goal.getConfirmedAmount());
        assertEquals(1, goal.getContributorsCount());

        // unconfirm 20 (last of student) -> confirmed=0, contributorsCount=0
        goal.unconfirm(bd(20), true);
        assertEquals(bd(0), goal.getConfirmedAmount());
        assertEquals(0, goal.getContributorsCount());
    }

    @Test
    @DisplayName("GoalEntity mode amounts and contributorsCount boundary tests (0, 1, -1, null)")
    void goalEntity_modeAmountsAndCounters_boundaryTests() {
        GoalEntity goal = new GoalEntity();

        goal.setContributorsCount(0);
        assertEquals(0, goal.getContributorsCount());
        goal.setContributorsCount(1);
        assertEquals(1, goal.getContributorsCount());
        assertThrows(IllegalArgumentException.class, () -> goal.setContributorsCount(-1));

        goal.setMinContribution(null);
        assertNull(goal.getMinContribution());
        goal.setMinContribution(bd(0));
        assertEquals(bd(0), goal.getMinContribution());
        goal.setMinContribution(bd(1));
        assertEquals(bd(1), goal.getMinContribution());
        assertThrows(IllegalArgumentException.class, () -> goal.setMinContribution(bd(-1)));

        goal.setMaxPerStudent(null);
        assertNull(goal.getMaxPerStudent());
        goal.setMaxPerStudent(bd(0));
        assertEquals(bd(0), goal.getMaxPerStudent());
        goal.setMaxPerStudent(bd(1));
        assertEquals(bd(1), goal.getMaxPerStudent());
        assertThrows(IllegalArgumentException.class, () -> goal.setMaxPerStudent(bd(-1)));

        goal.setFixedAmount(null);
        assertNull(goal.getFixedAmount());
        goal.setFixedAmount(bd(0));
        assertEquals(bd(0), goal.getFixedAmount());
        goal.setFixedAmount(bd(1));
        assertEquals(bd(1), goal.getFixedAmount());
        assertThrows(IllegalArgumentException.class, () -> goal.setFixedAmount(bd(-1)));
    }

    static Stream<Arguments> contributionAmountBoundaries() {
        return Stream.of(
                Arguments.of(0L, 0L, true),
                Arguments.of(1L, 0L, true),
                Arguments.of(0L, 1L, true),
                Arguments.of(1L, 1L, true),
                Arguments.of(100L, 50L, true),
                Arguments.of(-1L, 0L, false),
                Arguments.of(0L, -1L, false),
                Arguments.of(-1L, -1L, false),
                Arguments.of(null, 0L, false),
                Arguments.of(0L, null, false)
        );
    }

    @ParameterizedTest(name = "Contribution amounts ({0}, {1}) valid={2}")
    @MethodSource("contributionAmountBoundaries")
    void contributionAmounts_shouldValidateBoundaries(
            Long confirmed, Long pending, boolean valid) {
        BigDecimal conf = confirmed != null ? bd(confirmed) : null;
        BigDecimal pend = pending != null ? bd(pending) : null;

        GoalContributionEntity contribution = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .confirmedAmount(conf)
                .pendingAmount(pend)
                .status(GoalContributionStatus.HOLD_REQUESTED)
                .itemStatus(GoalItemDeliveryStatus.PENDING)
                .build();

        if (valid) {
            contribution.validateAmountInvariants();
            assertEquals(conf, contribution.getConfirmedAmount());
            assertEquals(pend, contribution.getPendingAmount());
        } else {
            assertThrows(IllegalArgumentException.class,
                    contribution::validateAmountInvariants);
        }
    }

    @Test
    @DisplayName("requestHold boundary testing: > 0 allowed, 0 / negative / null rejected on REJECTED row")
    void requestHold_shouldEnforceBoundaries() {
        GoalContributionEntity contribution = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(GoalContributionStatus.REJECTED)
                .confirmedAmount(bd(0))
                .pendingAmount(bd(0))
                .build();

        // Positive amount allowed
        contribution.requestHold(bd(100));
        assertEquals(GoalContributionStatus.HOLD_REQUESTED, contribution.getStatus());
        assertEquals(bd(100), contribution.getPendingAmount());
        assertEquals(bd(0), contribution.getConfirmedAmount());

        // When rejected again: zero, negative, or null amount rejected
        contribution.applyRejected();
        assertThrows(IllegalArgumentException.class, () -> contribution.requestHold(bd(0)));
        assertThrows(IllegalArgumentException.class, () -> contribution.requestHold(bd(-1)));
        assertThrows(IllegalArgumentException.class, () -> contribution.requestHold(null));
        assertEquals(GoalContributionStatus.REJECTED, contribution.getStatus());
    }

    @Test
    @DisplayName("JPA prePersist rejects invalid GoalEntity row on saveAndFlush")
    void prePersist_shouldRejectInvalidGoalEntityOnPersist() {
        // Confirmed amount > committed amount violates invariant
        GoalEntity invalidGoal = buildValidGoal(bd(150), bd(100), bd(200));

        Exception ex = assertThrows(Exception.class, () -> goalRepository.saveAndFlush(invalidGoal));
        assertTrue(hasIllegalArgumentExceptionCause(ex),
                "Expected IllegalArgumentException in root cause chain");
        assertEquals(0, goalRepository.count());
    }

    @Test
    @DisplayName("JPA preUpdate rejects invalid GoalEntity amounts on flush")
    void preUpdate_shouldRejectInvalidGoalEntityOnUpdate() {
        GoalEntity valid = goalRepository.saveAndFlush(buildValidGoal(bd(50), bd(100), bd(200)));
        entityManager.clear();

        GoalEntity reloaded = goalRepository.findById(valid.getId()).orElseThrow();
        reloaded.preUpdate(); // valid

        // Manually break triplet invariant to verify preUpdate guard
        GoalEntity broken = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(reloaded.getId())
                .goalRef(reloaded.getGoalRef())
                .courseId(reloaded.getCourseId())
                .professorId(reloaded.getProfessorId())
                .title(reloaded.getTitle())
                .benefitType(reloaded.getBenefitType())
                .confirmedAmount(bd(250)) // violates <= committedAmount (100)
                .committedAmount(bd(100))
                .targetAmount(bd(200))
                .status(GoalStatus.OPEN)
                .deleted(false)
                .createdAt(reloaded.getCreatedAt())
                .build();

        assertThrows(IllegalArgumentException.class, broken::preUpdate);
    }

    @Test
    @DisplayName("JPA prePersist rejects invalid GoalContributionEntity row on saveAndFlush")
    void prePersist_shouldRejectInvalidGoalContributionEntityOnPersist() {
        GoalEntity goal = goalRepository.saveAndFlush(buildValidGoal(bd(0), bd(0), bd(500)));

        GoalContributionEntity invalidContribution = buildValidContribution(
                goal.getId(), "student-inv-1", bd(-1), bd(50));

        Exception ex = assertThrows(Exception.class,
                () -> contributionRepository.saveAndFlush(invalidContribution));
        assertTrue(hasIllegalArgumentExceptionCause(ex),
                "Expected IllegalArgumentException in root cause chain");
        assertEquals(0, contributionRepository.count());
    }

    @Test
    @DisplayName("JPA preUpdate rejects invalid GoalContributionEntity amounts")
    void preUpdate_shouldRejectInvalidGoalContributionOnUpdate() {
        GoalContributionEntity invalid = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .confirmedAmount(bd(50))
                .pendingAmount(bd(-1))
                .build();

        assertThrows(IllegalArgumentException.class, invalid::preUpdate);
    }

    private static boolean hasIllegalArgumentExceptionCause(Throwable ex) {
        Throwable current = ex;
        while (current != null) {
            if (current instanceof IllegalArgumentException) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }
}
