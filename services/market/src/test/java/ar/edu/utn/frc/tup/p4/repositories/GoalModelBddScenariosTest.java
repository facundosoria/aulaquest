package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionRequestEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.exceptions.IllegalGoalContributionStateTransitionException;
import ar.edu.utn.frc.tup.p4.exceptions.IllegalGoalStateTransitionException;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalItemDeliveryStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.dao.DataIntegrityViolationException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BDD scenarios 1-3 of the collective goal domain model story (US-9464 T06 /
 * Task-9490).
 *
 * <ol>
 *   <li>BDD 1: A goal created as {@link GoalStatus#DRAFT} is published to
 *   {@link GoalStatus#OPEN} with {@code published_at} set, after which only
 *   allowed canonical transitions apply.</li>
 *   <li>BDD 2: An individual contribution navigates the full multi-phase
 *   lifecycle across retries, confirmation, increase, charge and item delivery:
 *   {@code HOLD_REQUESTED -> REJECTED -> HOLD_REQUESTED (same row) -> HELD ->
 *   INCREASE_REQUESTED -> HELD (on rejection) -> INCREASE_REQUESTED -> HELD -> CHARGED},
 *   with {@code itemStatus} progressing {@code PENDING -> ITEM_REQUESTED -> ITEM_CREDITED}.</li>
 *   <li>BDD 3: Duplicates are rejected by the relational unique constraints
 *   {@code uk_goal_goal_ref}, {@code uk_goal_contribution_goal_student}, and
 *   {@code uk_goal_contribution_request_student_idempotency_key} (CA3).</li>
 * </ol>
 */
@DataJpaTest
@DisplayName("Goal model BDD scenario tests (US-9464 T06 / Task-9490)")
class GoalModelBddScenariosTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String PROFESSOR_ID = "PROF_2026";
    private static final LocalDateTime CLOSES_AT = LocalDateTime.of(2026, 12, 31, 23, 59);

    @Autowired
    private GoalRepository goalRepository;

    @Autowired
    private GoalContributionRepository contributionRepository;

    @Autowired
    private GoalContributionRequestRepository requestRepository;

    @Autowired
    private TestEntityManager entityManager;

    private static BigDecimal bd(long val) {
        return BigDecimal.valueOf(val).setScale(GoalEntity.PRICE_SCALE, RoundingMode.HALF_UP);
    }

    private GoalEntity buildGoal(GoalStatus status, LocalDateTime publishedAt) {
        return GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .professorId(PROFESSOR_ID)
                .title("Meta colectiva BDD")
                .description("Scenario test collective goal")
                .benefitType(GoalBenefitType.ITEM)
                .sourceOfferId(10L)
                .templateId("shield-basic")
                .itemType(ItemType.SHIELD)
                .itemName("Escudo BDD")
                .itemDescription("Protege 1 intento fallido")
                .itemConfiguration("{\"charges\":1}")
                .targetAmount(bd(1000))
                .committedAmount(bd(0))
                .confirmedAmount(bd(0))
                .contributorsCount(0)
                .contributionMode(GoalContributionMode.FREE)
                .minContribution(bd(50))
                .maxPerStudent(bd(500))
                .onFailure(GoalFailurePolicy.REFUND)
                .closesAt(CLOSES_AT)
                .publishedAt(publishedAt)
                .status(status)
                .deleted(false)
                .build();
    }

    @Test
    @DisplayName("BDD 1: Given a goal created as DRAFT, When published, Then status becomes OPEN with published_at "
            + "set and then only allowed transitions apply")
    void bddScenario1_goalDraftPublicationAndAllowedTransitions() {
        // Given: A collective goal is created in DRAFT state
        GoalEntity draft = buildGoal(GoalStatus.DRAFT, null);
        GoalEntity savedDraft = goalRepository.saveAndFlush(draft);
        entityManager.clear();

        GoalEntity reloaded = goalRepository.findById(savedDraft.getId()).orElseThrow();
        assertEquals(GoalStatus.DRAFT, reloaded.getStatus());
        assertNull(reloaded.getPublishedAt());
        assertFalse(reloaded.getDeleted());

        // When: The professor publishes the goal via domain method
        reloaded.publish();
        GoalEntity published = goalRepository.saveAndFlush(reloaded);
        entityManager.clear();

        // Then: Status is OPEN and published_at is populated
        GoalEntity openGoal = goalRepository.findById(published.getId()).orElseThrow();
        assertEquals(GoalStatus.OPEN, openGoal.getStatus());
        assertNotNull(openGoal.getPublishedAt());

        // And: Disallowed transitions from OPEN are rejected
        assertThrows(IllegalGoalStateTransitionException.class,
                () -> openGoal.transitionTo(GoalStatus.DRAFT));
        assertThrows(IllegalGoalStateTransitionException.class,
                openGoal::markFunded);
        assertThrows(IllegalGoalStateTransitionException.class,
                openGoal::discard);
        assertEquals(GoalStatus.OPEN, openGoal.getStatus());

        // And: Allowed transition OPEN -> SETTLING succeeds
        openGoal.startSettling();
        GoalEntity settlingGoal = goalRepository.saveAndFlush(openGoal);
        assertEquals(GoalStatus.SETTLING, settlingGoal.getStatus());

        // And: Disallowed transition from SETTLING (e.g. CANCELLED) is rejected
        assertThrows(IllegalGoalStateTransitionException.class,
                settlingGoal::cancel);
        assertEquals(GoalStatus.SETTLING, settlingGoal.getStatus());

        // And: Allowed transition SETTLING -> FUNDED succeeds to terminal state
        settlingGoal.markFunded();
        GoalEntity fundedGoal = goalRepository.saveAndFlush(settlingGoal);
        assertEquals(GoalStatus.FUNDED, fundedGoal.getStatus());

        // Terminal state rejects all further transitions
        assertThrows(IllegalGoalStateTransitionException.class,
                () -> fundedGoal.transitionTo(GoalStatus.OPEN));
    }

    @Test
    @DisplayName("BDD 2: Given an item reward goal, When contribution is rejected then retried, confirmed, "
            + "increased, rejected (keeping confirmed), increased and charged, Then contribution goes through full "
            + "lifecycle and itemStatus PENDING -> ITEM_REQUESTED -> ITEM_CREDITED")
    void bddScenario2_contributionLifecycle_retryOnSameRowAndItemDelivery() {
        // Given: An OPEN collective goal with an item reward
        GoalEntity goal = goalRepository.saveAndFlush(buildGoal(GoalStatus.OPEN, LocalDateTime.now()));

        // When (step 1): Initial hold requested via domain method
        GoalContributionEntity contribution = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(goal.getId())
                .studentId("student-bdd-2")
                .itemStatus(GoalContributionEntity.initialItemStatusFor(GoalBenefitType.ITEM))
                .build();
        contribution.requestHold(bd(100));
        GoalContributionEntity saved = contributionRepository.saveAndFlush(contribution);
        Long initialRowId = saved.getId();
        assertNotNull(initialRowId);
        assertEquals(GoalContributionStatus.HOLD_REQUESTED, saved.getStatus());
        assertEquals(GoalItemDeliveryStatus.PENDING, saved.getItemStatus());
        assertEquals(bd(100), saved.getPendingAmount());
        assertEquals(bd(0), saved.getConfirmedAmount());

        // When (step 2): Accounting rejects initial hold (e.g. insufficient funds) via domain method
        saved.applyRejected();
        saved = contributionRepository.saveAndFlush(saved);
        assertEquals(initialRowId, saved.getId());
        assertEquals(GoalContributionStatus.REJECTED, saved.getStatus());
        assertEquals(GoalItemDeliveryStatus.PENDING, saved.getItemStatus());
        assertEquals(bd(0), saved.getPendingAmount());
        assertEquals(bd(0), saved.getConfirmedAmount());

        // When (step 3): Student retries on the EXACT SAME ROW (CA2 / Taiga #9490)
        saved.requestHold(bd(100));
        saved = contributionRepository.saveAndFlush(saved);
        assertEquals(initialRowId, saved.getId());
        assertEquals(GoalContributionStatus.HOLD_REQUESTED, saved.getStatus());
        assertEquals(bd(100), saved.getPendingAmount());
        assertEquals(bd(0), saved.getConfirmedAmount());

        // When (step 4): Accounting confirms the initial hold via domain method
        saved.applyHeld("hold-bdd-2", bd(100));
        saved = contributionRepository.saveAndFlush(saved);
        assertEquals(initialRowId, saved.getId());
        assertEquals(GoalContributionStatus.HELD, saved.getStatus());
        assertEquals(bd(100), saved.getConfirmedAmount());
        assertEquals(bd(0), saved.getPendingAmount());
        assertEquals("hold-bdd-2", saved.getHoldId());

        // When (step 5): Student requests a hold increase in free mode
        saved.requestIncrease(bd(50));
        saved = contributionRepository.saveAndFlush(saved);
        assertEquals(initialRowId, saved.getId());
        assertEquals(GoalContributionStatus.INCREASE_REQUESTED, saved.getStatus());
        assertEquals(bd(50), saved.getPendingAmount());
        assertEquals(bd(100), saved.getConfirmedAmount());

        // When (step 5b): Accounting rejects the increase -> HELD keeping confirmed amount intact (Taiga #9490)
        saved.applyRejected();
        saved = contributionRepository.saveAndFlush(saved);
        assertEquals(initialRowId, saved.getId());
        assertEquals(GoalContributionStatus.HELD, saved.getStatus());
        assertEquals(bd(100), saved.getConfirmedAmount());
        assertEquals(bd(0), saved.getPendingAmount());

        // When (step 5c): Student requests the increase again
        saved.requestIncrease(bd(50));
        saved = contributionRepository.saveAndFlush(saved);
        assertEquals(initialRowId, saved.getId());
        assertEquals(GoalContributionStatus.INCREASE_REQUESTED, saved.getStatus());
        assertEquals(bd(50), saved.getPendingAmount());
        assertEquals(bd(100), saved.getConfirmedAmount());

        // When (step 6): Accounting confirms the hold increase
        saved.applyHeld("hold-bdd-2", bd(150));
        saved = contributionRepository.saveAndFlush(saved);
        assertEquals(initialRowId, saved.getId());
        assertEquals(GoalContributionStatus.HELD, saved.getStatus());
        assertEquals(bd(150), saved.getConfirmedAmount());
        assertEquals(bd(0), saved.getPendingAmount());

        // When (step 7): Goal reaches target and batch debit settles
        saved.markCharged();
        saved = contributionRepository.saveAndFlush(saved);
        assertEquals(initialRowId, saved.getId());
        assertEquals(GoalContributionStatus.CHARGED, saved.getStatus());

        // When (step 8): Reward item delivery requested to Users service
        saved.markItemRequested(LocalDateTime.now());
        saved = contributionRepository.saveAndFlush(saved);
        assertEquals(initialRowId, saved.getId());
        assertEquals(GoalItemDeliveryStatus.ITEM_REQUESTED, saved.getItemStatus());
        assertNotNull(saved.getItemRequestedAt());

        // When (step 9): Users service credits item to student inventory
        saved.markItemCredited();
        saved = contributionRepository.saveAndFlush(saved);
        entityManager.clear();

        // Then: Reloaded row verifies complete end state on the single persistent row
        GoalContributionEntity finalState = contributionRepository.findById(initialRowId).orElseThrow();
        assertEquals(initialRowId, finalState.getId());
        assertEquals(GoalContributionStatus.CHARGED, finalState.getStatus());
        assertEquals(GoalItemDeliveryStatus.ITEM_CREDITED, finalState.getItemStatus());
        assertEquals(bd(150), finalState.getConfirmedAmount());
        assertEquals(bd(0), finalState.getPendingAmount());
        assertEquals("hold-bdd-2", finalState.getHoldId());
        assertNotNull(finalState.getItemRequestedAt());

        // And: Both terminal states reject further transitions
        assertThrows(IllegalGoalContributionStateTransitionException.class,
                finalState::markReleased);
        assertThrows(IllegalGoalContributionStateTransitionException.class,
                finalState::markItemFailed);
    }

    @Test
    @DisplayName("BDD 3: Given persisted goal, contribution, and request, When duplicate keys are inserted, "
            + "Then unique constraints reject duplicates and independent valid combinations succeed")
    void bddScenario3_uniqueConstraintEnforcement_andPositiveBoundaries() {
        // Given: Persisted initial goal, contribution, and idempotency request
        UUID sharedGoalRef = UUID.randomUUID();
        GoalEntity goal1 = buildGoal(GoalStatus.OPEN, LocalDateTime.now());
        goal1.setGoalRef(sharedGoalRef);
        GoalEntity savedGoal1 = goalRepository.saveAndFlush(goal1);

        GoalContributionEntity contribution1 = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(savedGoal1.getId())
                .studentId("student-bdd-3A")
                .confirmedAmount(bd(50))
                .pendingAmount(bd(0))
                .status(GoalContributionStatus.HELD)
                .itemStatus(GoalItemDeliveryStatus.PENDING)
                .build();
        contributionRepository.saveAndFlush(contribution1);

        GoalContributionRequestEntity request1 = GoalContributionRequestEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(savedGoal1.getId())
                .studentId("student-bdd-3A")
                .idempotencyKey("idem-key-999")
                .requestFingerprint("a".repeat(64))
                .contributionId(contribution1.getId())
                .requestedAmount(bd(50))
                .effectiveAmount(bd(50))
                .build();
        requestRepository.saveAndFlush(request1);

        // When & Then (1): Duplicate goal_ref is rejected (uk_goal_goal_ref)
        GoalEntity duplicateGoal = buildGoal(GoalStatus.DRAFT, null);
        duplicateGoal.setGoalRef(sharedGoalRef);
        assertThrows(DataIntegrityViolationException.class,
                () -> goalRepository.saveAndFlush(duplicateGoal));
        entityManager.clear();

        // When & Then (2): Duplicate (goal_id, student_id) is rejected (uk_goal_contribution_goal_student)
        GoalContributionEntity duplicateContribution = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(savedGoal1.getId())
                .studentId("student-bdd-3A")
                .confirmedAmount(bd(10))
                .pendingAmount(bd(0))
                .status(GoalContributionStatus.HOLD_REQUESTED)
                .itemStatus(GoalItemDeliveryStatus.PENDING)
                .build();
        assertThrows(DataIntegrityViolationException.class,
                () -> contributionRepository.saveAndFlush(duplicateContribution));
        entityManager.clear();

        // When & Then (3): Duplicate (student_id, idempotency_key) is rejected (uk_goal_contribution_request...)
        GoalContributionRequestEntity duplicateRequest = GoalContributionRequestEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(savedGoal1.getId())
                .studentId("student-bdd-3A")
                .idempotencyKey("idem-key-999")
                .requestFingerprint("b".repeat(64))
                .contributionId(contribution1.getId())
                .effectiveAmount(bd(50))
                .build();
        assertThrows(DataIntegrityViolationException.class,
                () -> requestRepository.saveAndFlush(duplicateRequest));
        entityManager.clear();

        // Positive boundary 1: Goal with distinct goal_ref commits
        GoalEntity distinctGoal = buildGoal(GoalStatus.OPEN, LocalDateTime.now());
        distinctGoal.setGoalRef(UUID.randomUUID());
        GoalEntity savedDistinctGoal = goalRepository.saveAndFlush(distinctGoal);
        assertNotNull(savedDistinctGoal.getId());

        // Positive boundary 2: Same student on different goal commits
        GoalContributionEntity sameStudentOtherGoal = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(savedDistinctGoal.getId())
                .studentId("student-bdd-3A")
                .confirmedAmount(bd(20))
                .pendingAmount(bd(0))
                .status(GoalContributionStatus.HELD)
                .itemStatus(GoalItemDeliveryStatus.PENDING)
                .build();
        GoalContributionEntity savedSameStudentOtherGoal =
                contributionRepository.saveAndFlush(sameStudentOtherGoal);
        assertNotNull(savedSameStudentOtherGoal.getId());

        // Positive boundary 3: Different student on same goal commits
        GoalContributionEntity differentStudentSameGoal = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(savedGoal1.getId())
                .studentId("student-bdd-3B")
                .confirmedAmount(bd(30))
                .pendingAmount(bd(0))
                .status(GoalContributionStatus.HELD)
                .itemStatus(GoalItemDeliveryStatus.PENDING)
                .build();
        GoalContributionEntity savedDiffStudent =
                contributionRepository.saveAndFlush(differentStudentSameGoal);
        assertNotNull(savedDiffStudent.getId());

        // Positive boundary 4: Different student sharing the same idempotencyKey commits
        GoalContributionRequestEntity diffStudentSameKey = GoalContributionRequestEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(savedGoal1.getId())
                .studentId("student-bdd-3B")
                .idempotencyKey("idem-key-999")
                .requestFingerprint("c".repeat(64))
                .contributionId(savedDiffStudent.getId())
                .effectiveAmount(bd(30))
                .build();
        GoalContributionRequestEntity savedDiffStudentRequest =
                requestRepository.saveAndFlush(diffStudentSameKey);
        assertNotNull(savedDiffStudentRequest.getId());
    }
}
