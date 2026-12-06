package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DataJpaTest
@DisplayName("GoalRepository @DataJpaTest tests")
class GoalRepositoryTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String COURSE_ID_OTHER = "COURSE_ALGO1_2026";
    private static final String PROFESSOR_ID = "PROF_101";
    private static final LocalDateTime CLOSES_AT = LocalDateTime.of(2026, 12, 1, 23, 59);
    private static final Pageable FIRST_PAGE =
            PageRequest.of(0, 20, Sort.by(Sort.Direction.ASC, "id"));

    @Autowired
    private GoalRepository goalRepository;

    @Autowired
    private TestEntityManager entityManager;

    private GoalEntity buildGoal(String courseId, GoalStatus status, boolean deleted) {
        return GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(courseId)
                .professorId(PROFESSOR_ID)
                .title("Meta colectiva escudo grupal")
                .description("Meta del curso para desbloquear un escudo por alumno")
                .benefitType(GoalBenefitType.ITEM)
                .sourceOfferId(10L)
                .templateId("shield-basic")
                .itemType(ItemType.SHIELD)
                .itemName("Escudo grupal")
                .itemDescription("Protege un intento fallido")
                .itemConfiguration("{\"charges\":1}")
                .targetAmount(new BigDecimal("1000.00"))
                .committedAmount(new BigDecimal("0.00"))
                .confirmedAmount(new BigDecimal("0.00"))
                .contributorsCount(0)
                .contributionMode(GoalContributionMode.FREE)
                .minContribution(new BigDecimal("50.00"))
                .maxPerStudent(new BigDecimal("500.00"))
                .onFailure(GoalFailurePolicy.REFUND)
                .closesAt(CLOSES_AT)
                .status(status)
                .deleted(deleted)
                .build();
    }

    @Test
    @DisplayName("saveAndFlush persists and rehydrates all GoalEntity fields and defaults")
    void saveAndFlush_shouldPersistAndRehydrateEveryField() {
        GoalEntity goal = buildGoal(COURSE_ID, GoalStatus.OPEN, false);

        GoalEntity saved = goalRepository.saveAndFlush(goal);
        entityManager.clear();

        GoalEntity reloaded = goalRepository.findById(saved.getId()).orElseThrow();
        assertNotNull(reloaded.getId());
        assertNotNull(reloaded.getGoalRef());
        assertEquals(COURSE_ID, reloaded.getCourseId());
        assertEquals(PROFESSOR_ID, reloaded.getProfessorId());
        assertEquals("Meta colectiva escudo grupal", reloaded.getTitle());
        assertEquals(GoalBenefitType.ITEM, reloaded.getBenefitType());
        assertEquals(10L, reloaded.getSourceOfferId());
        assertEquals("shield-basic", reloaded.getTemplateId());
        assertEquals(ItemType.SHIELD, reloaded.getItemType());
        assertEquals("Escudo grupal", reloaded.getItemName());
        assertEquals("{\"charges\":1}", reloaded.getItemConfiguration());
        assertEquals(new BigDecimal("1000.00"), reloaded.getTargetAmount());
        assertEquals(new BigDecimal("0.00"), reloaded.getCommittedAmount());
        assertEquals(new BigDecimal("0.00"), reloaded.getConfirmedAmount());
        assertEquals(0, reloaded.getContributorsCount());
        assertEquals(GoalContributionMode.FREE, reloaded.getContributionMode());
        assertEquals(new BigDecimal("50.00"), reloaded.getMinContribution());
        assertEquals(new BigDecimal("500.00"), reloaded.getMaxPerStudent());
        assertEquals(GoalFailurePolicy.REFUND, reloaded.getOnFailure());
        assertEquals(CLOSES_AT, reloaded.getClosesAt());
        assertEquals(GoalStatus.OPEN, reloaded.getStatus());
        assertEquals(0L, reloaded.getVersion());
        assertFalse(reloaded.getDeleted());
        assertNotNull(reloaded.getCreatedAt());
        assertNotNull(reloaded.getUpdatedAt());
    }

    @Test
    @DisplayName("CA3: duplicate goal_ref is rejected by uk_goal_goal_ref with DataIntegrityViolationException")
    void saveAndFlush_shouldThrowDataIntegrityViolation_whenGoalRefIsDuplicated() {
        UUID sharedRef = UUID.randomUUID();
        GoalEntity first = buildGoal(COURSE_ID, GoalStatus.OPEN, false);
        first.setGoalRef(sharedRef);
        goalRepository.saveAndFlush(first);

        GoalEntity second = buildGoal(COURSE_ID_OTHER, GoalStatus.DRAFT, false);
        second.setGoalRef(sharedRef);

        assertThrows(DataIntegrityViolationException.class,
                () -> goalRepository.saveAndFlush(second));
    }

    @Test
    @DisplayName("findByGoalRef returns the matching goal when present and empty when unknown")
    void findByGoalRef_shouldReturnGoalWhenPresentAndEmptyWhenUnknown() {
        GoalEntity saved = goalRepository.saveAndFlush(buildGoal(COURSE_ID, GoalStatus.OPEN, false));

        Optional<GoalEntity> found = goalRepository.findByGoalRef(saved.getGoalRef());
        assertTrue(found.isPresent());
        assertEquals(saved.getId(), found.get().getId());

        Optional<GoalEntity> missing = goalRepository.findByGoalRef(UUID.randomUUID());
        assertTrue(missing.isEmpty());
    }

    @Test
    @DisplayName("findByIdAndCourseIdAndDeletedFalse returns goal only when id, course, and deleted=false match")
    void findByIdAndCourseIdAndDeletedFalse_shouldFilterByIdCourseAndDeletedFlag() {
        GoalEntity activeGoal = goalRepository.saveAndFlush(
                buildGoal(COURSE_ID, GoalStatus.OPEN, false));
        GoalEntity deletedGoal = goalRepository.saveAndFlush(
                buildGoal(COURSE_ID, GoalStatus.DRAFT, true));
        GoalEntity otherCourseGoal = goalRepository.saveAndFlush(
                buildGoal(COURSE_ID_OTHER, GoalStatus.OPEN, false));

        Optional<GoalEntity> found = goalRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, 
                activeGoal.getId(), COURSE_ID);
        assertTrue(found.isPresent());
        assertEquals(activeGoal.getId(), found.get().getId());

        assertTrue(goalRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, 
                99999L, COURSE_ID).isEmpty());
        assertTrue(goalRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, 
                activeGoal.getId(), COURSE_ID_OTHER).isEmpty());
        assertTrue(goalRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, 
                otherCourseGoal.getId(), COURSE_ID).isEmpty());
        assertTrue(goalRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, 
                deletedGoal.getId(), COURSE_ID).isEmpty());
    }

    @Test
    @DisplayName("findByIdForUpdate acquires pessimistic write lock by id")
    void findByIdForUpdate_shouldFindAndLockGoalById() {
        GoalEntity goal = goalRepository.saveAndFlush(
                buildGoal(COURSE_ID, GoalStatus.OPEN, false));

        Optional<GoalEntity> locked = goalRepository.findByIdForUpdate(goal.getId());
        assertTrue(locked.isPresent());
        assertEquals(goal.getId(), locked.get().getId());

        assertTrue(goalRepository.findByIdForUpdate(99999L).isEmpty());
    }

    @Test
    @DisplayName("findByIdAndCourseIdAndDeletedFalseForUpdate locks and returns goal only when active in course")
    void findByIdAndCourseIdAndDeletedFalseForUpdate_shouldLockAndFilterCorrectly() {
        GoalEntity activeGoal = goalRepository.saveAndFlush(
                buildGoal(COURSE_ID, GoalStatus.OPEN, false));
        GoalEntity discardedDraft = buildGoal(COURSE_ID, GoalStatus.DRAFT, false);
        discardedDraft.discard();
        GoalEntity savedDiscarded = goalRepository.saveAndFlush(discardedDraft);

        Optional<GoalEntity> locked = goalRepository.findByIdAndCourseIdAndDeletedFalseForUpdate(TestOrganizations.ORG_A, 
                activeGoal.getId(), COURSE_ID);
        assertTrue(locked.isPresent());
        assertEquals(activeGoal.getId(), locked.get().getId());

        assertTrue(goalRepository.findByIdAndCourseIdAndDeletedFalseForUpdate(TestOrganizations.ORG_A, 
                99999L, COURSE_ID).isEmpty());
        assertTrue(goalRepository.findByIdAndCourseIdAndDeletedFalseForUpdate(TestOrganizations.ORG_A, 
                activeGoal.getId(), COURSE_ID_OTHER).isEmpty());
        assertTrue(goalRepository.findByIdAndCourseIdAndDeletedFalseForUpdate(TestOrganizations.ORG_A, 
                savedDiscarded.getId(), COURSE_ID).isEmpty());
    }

    @Test
    @DisplayName("findByStatusAndClosesAtLessThanEqual includes exact boundary and earlier closesAt")
    void findByStatusAndClosesAtLessThanEqual_shouldIncludeBoundaryAndFilterStatus() {
        LocalDateTime threshold = LocalDateTime.of(2026, 7, 1, 18, 0);

        GoalEntity exactBoundary = buildGoal(COURSE_ID, GoalStatus.OPEN, false);
        exactBoundary.setClosesAt(threshold);
        goalRepository.saveAndFlush(exactBoundary);

        GoalEntity earlier = buildGoal(COURSE_ID, GoalStatus.OPEN, false);
        earlier.setClosesAt(threshold.minusMinutes(30));
        goalRepository.saveAndFlush(earlier);

        GoalEntity later = buildGoal(COURSE_ID, GoalStatus.OPEN, false);
        later.setClosesAt(threshold.plusMinutes(1));
        goalRepository.saveAndFlush(later);

        GoalEntity differentStatus = buildGoal(COURSE_ID, GoalStatus.SETTLING, false);
        differentStatus.setClosesAt(threshold.minusMinutes(10));
        goalRepository.saveAndFlush(differentStatus);

        List<GoalEntity> closingGoals = goalRepository.findByStatusAndClosesAtLessThanEqual(
                GoalStatus.OPEN, threshold);

        assertEquals(2, closingGoals.size());
        assertTrue(closingGoals.stream().anyMatch(g -> g.getId().equals(exactBoundary.getId())));
        assertTrue(closingGoals.stream().anyMatch(g -> g.getId().equals(earlier.getId())));
    }

    @Test
    @DisplayName("findByStatusAndClosesAtLessThanEqual respects limit parameter")
    void findByStatusAndClosesAtLessThanEqual_shouldRespectLimit() {
        LocalDateTime threshold = LocalDateTime.of(2026, 7, 1, 18, 0);

        GoalEntity g1 = buildGoal(COURSE_ID, GoalStatus.OPEN, false);
        g1.setClosesAt(threshold.minusHours(2));
        goalRepository.saveAndFlush(g1);

        GoalEntity g2 = buildGoal(COURSE_ID, GoalStatus.OPEN, false);
        g2.setClosesAt(threshold.minusHours(1));
        goalRepository.saveAndFlush(g2);

        List<GoalEntity> limited = goalRepository.findByStatusAndClosesAtLessThanEqual(
                GoalStatus.OPEN, threshold, Limit.of(1));

        assertEquals(1, limited.size());
    }

    @Test
    @DisplayName("findByStatusIn returns goals in specified statuses for startup recovery")
    void findByStatusIn_shouldReturnMatchingStatuses() {
        GoalEntity settling = goalRepository.saveAndFlush(
                buildGoal(COURSE_ID, GoalStatus.SETTLING, false));
        GoalEntity forfeiting = goalRepository.saveAndFlush(
                buildGoal(COURSE_ID, GoalStatus.FORFEITING, false));
        goalRepository.saveAndFlush(
                buildGoal(COURSE_ID, GoalStatus.OPEN, false));
        goalRepository.saveAndFlush(
                buildGoal(COURSE_ID, GoalStatus.DRAFT, false));

        List<GoalEntity> recovering = goalRepository.findByStatusIn(
                List.of(GoalStatus.SETTLING, GoalStatus.FORFEITING));

        assertEquals(2, recovering.size());
        assertTrue(recovering.stream().anyMatch(g -> g.getId().equals(settling.getId())));
        assertTrue(recovering.stream().anyMatch(g -> g.getId().equals(forfeiting.getId())));
    }

    @Test
    @DisplayName("findByCourseIdAndDeletedFalse returns only non-deleted goals of the course")
    void findByCourseIdAndDeletedFalse_shouldExcludeDeletedAndOtherCourses() {
        GoalEntity first = goalRepository.saveAndFlush(
                buildGoal(COURSE_ID, GoalStatus.DRAFT, false));
        GoalEntity second = goalRepository.saveAndFlush(
                buildGoal(COURSE_ID, GoalStatus.OPEN, false));
        goalRepository.saveAndFlush(buildGoal(COURSE_ID, GoalStatus.DRAFT, true));
        goalRepository.saveAndFlush(buildGoal(COURSE_ID_OTHER, GoalStatus.OPEN, false));

        Page<GoalEntity> page = goalRepository.findByOrganizationIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, COURSE_ID, FIRST_PAGE);

        assertEquals(2, page.getTotalElements());
        assertEquals(List.of(first.getId(), second.getId()),
                page.getContent().stream().map(GoalEntity::getId).toList());

        Page<GoalEntity> emptyPage = goalRepository.findByOrganizationIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, 
                "UNKNOWN_COURSE", FIRST_PAGE);
        assertTrue(emptyPage.isEmpty());
    }

    @Test
    @DisplayName("the cohort archive reads the non-deleted goals of its organization and course only")
    void findByOrganizationIdAndCourseIdAndDeletedFalse_list_shouldScopeByOrganization() {
        GoalEntity mine = goalRepository.saveAndFlush(buildGoal(COURSE_ID, GoalStatus.OPEN, false));
        goalRepository.saveAndFlush(buildGoal(COURSE_ID, GoalStatus.DRAFT, true));
        goalRepository.saveAndFlush(buildGoal(COURSE_ID_OTHER, GoalStatus.OPEN, false));
        GoalEntity otherOrganization = buildGoal(COURSE_ID, GoalStatus.OPEN, false);
        otherOrganization.setOrganizationId(TestOrganizations.ORG_B);
        goalRepository.saveAndFlush(otherOrganization);

        assertEquals(List.of(mine.getId()), goalRepository
                .findByOrganizationIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, COURSE_ID).stream()
                .map(GoalEntity::getId).toList());
        assertEquals(List.of(otherOrganization.getId()), goalRepository
                .findByOrganizationIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_B, COURSE_ID).stream()
                .map(GoalEntity::getId).toList());
    }

    @Test
    @DisplayName("the organizations of a course are the distinct ones that own non-deleted goals")
    void findOrganizationIdsByCourseId_shouldReturnTheDistinctOrganizationsOfLiveGoals() {
        goalRepository.saveAndFlush(buildGoal(COURSE_ID, GoalStatus.OPEN, false));
        goalRepository.saveAndFlush(buildGoal(COURSE_ID, GoalStatus.DRAFT, false));
        GoalEntity otherOrganization = buildGoal(COURSE_ID, GoalStatus.OPEN, false);
        otherOrganization.setOrganizationId(TestOrganizations.ORG_B);
        goalRepository.saveAndFlush(otherOrganization);
        GoalEntity deletedElsewhere = buildGoal(COURSE_ID, GoalStatus.DRAFT, true);
        deletedElsewhere.setOrganizationId(java.util.UUID.fromString("00000000-0000-4000-8000-000000000003"));
        goalRepository.saveAndFlush(deletedElsewhere);

        assertEquals(java.util.Set.of(TestOrganizations.ORG_A, TestOrganizations.ORG_B),
                new java.util.HashSet<>(goalRepository.findOrganizationIdsByCourseId(COURSE_ID)));
        assertTrue(goalRepository.findOrganizationIdsByCourseId("UNKNOWN_COURSE").isEmpty());
    }

    @Test
    @DisplayName("findByCourseIdAndStatusAndDeletedFalse filters by course, status, and deleted=false")
    void findByCourseIdAndStatusAndDeletedFalse_shouldFilterByCourseStatusAndDeleted() {
        GoalEntity openGoal = goalRepository.saveAndFlush(
                buildGoal(COURSE_ID, GoalStatus.OPEN, false));
        GoalEntity draftGoal = goalRepository.saveAndFlush(
                buildGoal(COURSE_ID, GoalStatus.DRAFT, false));
        goalRepository.saveAndFlush(buildGoal(COURSE_ID, GoalStatus.DRAFT, true));
        goalRepository.saveAndFlush(buildGoal(COURSE_ID_OTHER, GoalStatus.OPEN, false));

        Page<GoalEntity> openPage = goalRepository.findByOrganizationIdAndCourseIdAndStatusAndDeletedFalse(TestOrganizations.ORG_A, 
                COURSE_ID, GoalStatus.OPEN, FIRST_PAGE);
        assertEquals(1, openPage.getTotalElements());
        assertEquals(openGoal.getId(), openPage.getContent().get(0).getId());

        Page<GoalEntity> draftPage = goalRepository.findByOrganizationIdAndCourseIdAndStatusAndDeletedFalse(TestOrganizations.ORG_A, 
                COURSE_ID, GoalStatus.DRAFT, FIRST_PAGE);
        assertEquals(1, draftPage.getTotalElements());
        assertEquals(draftGoal.getId(), draftPage.getContent().get(0).getId());

        Page<GoalEntity> fundedPage = goalRepository.findByOrganizationIdAndCourseIdAndStatusAndDeletedFalse(TestOrganizations.ORG_A, 
                COURSE_ID, GoalStatus.FUNDED, FIRST_PAGE);
        assertTrue(fundedPage.isEmpty());
    }

    @Test
    @DisplayName("findByCourseIdAndStatusInAndDeletedFalse filters by multiple statuses and paginates")
    void findByCourseIdAndStatusInAndDeletedFalse_shouldFilterAndPaginate() {
        GoalEntity open = goalRepository.saveAndFlush(
                buildGoal(COURSE_ID, GoalStatus.OPEN, false));
        GoalEntity settling = goalRepository.saveAndFlush(
                buildGoal(COURSE_ID, GoalStatus.SETTLING, false));
        goalRepository.saveAndFlush(
                buildGoal(COURSE_ID, GoalStatus.DRAFT, false));
        goalRepository.saveAndFlush(
                buildGoal(COURSE_ID, GoalStatus.OPEN, true));
        goalRepository.saveAndFlush(
                buildGoal(COURSE_ID_OTHER, GoalStatus.OPEN, false));

        Page<GoalEntity> page = goalRepository.findByOrganizationIdAndCourseIdAndStatusInAndDeletedFalse(TestOrganizations.ORG_A, 
                COURSE_ID, List.of(GoalStatus.OPEN, GoalStatus.SETTLING), FIRST_PAGE);

        assertEquals(2, page.getTotalElements());
        List<Long> ids = page.getContent().stream().map(GoalEntity::getId).toList();
        assertTrue(ids.contains(open.getId()));
        assertTrue(ids.contains(settling.getId()));
    }

    @Test
    @DisplayName("CA4: @Version starts at 0, increments on update, and rejects a stale detached write")
    void version_shouldStartAtZeroIncrementOnUpdateAndRejectStaleDetachedWrite() {
        GoalEntity saved = goalRepository.saveAndFlush(
                buildGoal(COURSE_ID, GoalStatus.OPEN, false));
        assertEquals(0L, saved.getVersion());

        saved.updateAmounts(new BigDecimal("100.00"), new BigDecimal("150.00"), new BigDecimal("1000.00"));
        GoalEntity updated = goalRepository.saveAndFlush(saved);
        assertEquals(1L, updated.getVersion());

        entityManager.clear();
        GoalEntity copyA = goalRepository.findById(updated.getId()).orElseThrow();
        entityManager.clear();
        GoalEntity copyB = goalRepository.findById(updated.getId()).orElseThrow();
        entityManager.clear();

        copyA.updateAmounts(new BigDecimal("200.00"), new BigDecimal("250.00"), new BigDecimal("1000.00"));
        GoalEntity afterA = goalRepository.saveAndFlush(copyA);
        assertEquals(2L, afterA.getVersion());

        copyB.setTitle("Edicion concurrente obsoleta");
        assertThrows(ObjectOptimisticLockingFailureException.class,
                () -> goalRepository.saveAndFlush(copyB));
    }

    @Test
    @DisplayName("findCandidateClosingSoonGoalIds matches only OPEN, non-deleted, unnotified goals within window")
    void findCandidateClosingSoonGoalIds_shouldMatchOnlyEligibleCandidateGoals() {
        LocalDateTime now = LocalDateTime.of(2026, 10, 1, 12, 0);
        LocalDateTime threshold = now.plusHours(24);

        // 1. Eligible: inside window, closes in 10h
        GoalEntity eligibleInside = buildGoal(COURSE_ID, GoalStatus.OPEN, false);
        eligibleInside.setClosesAt(now.plusHours(10));
        eligibleInside = goalRepository.saveAndFlush(eligibleInside);

        // 2. Boundary: exactly on upper threshold (now + 24h)
        GoalEntity eligibleBoundary = buildGoal(COURSE_ID, GoalStatus.OPEN, false);
        eligibleBoundary.setClosesAt(threshold);
        eligibleBoundary = goalRepository.saveAndFlush(eligibleBoundary);

        // 3. Excluded: beyond window (now + 24h + 1m)
        GoalEntity beyondWindow = buildGoal(COURSE_ID, GoalStatus.OPEN, false);
        beyondWindow.setClosesAt(threshold.plusMinutes(1));
        goalRepository.saveAndFlush(beyondWindow);

        // 4. Excluded: exactly on lower bound (now)
        GoalEntity onLowerBound = buildGoal(COURSE_ID, GoalStatus.OPEN, false);
        onLowerBound.setClosesAt(now);
        goalRepository.saveAndFlush(onLowerBound);

        // 5. Excluded: already expired (now - 1h)
        GoalEntity expired = buildGoal(COURSE_ID, GoalStatus.OPEN, false);
        expired.setClosesAt(now.minusHours(1));
        goalRepository.saveAndFlush(expired);

        // 6. Excluded: already notified (closingSoonNotifiedAt != null)
        GoalEntity alreadyNotified = buildGoal(COURSE_ID, GoalStatus.OPEN, false);
        alreadyNotified.setClosesAt(now.plusHours(5));
        alreadyNotified.setClosingSoonNotifiedAt(now.minusHours(2));
        goalRepository.saveAndFlush(alreadyNotified);

        // 7. Excluded: deleted = true
        GoalEntity deleted = buildGoal(COURSE_ID, GoalStatus.OPEN, true);
        deleted.setClosesAt(now.plusHours(5));
        goalRepository.saveAndFlush(deleted);

        // 8. Excluded: non-OPEN status (DRAFT)
        GoalEntity draft = buildGoal(COURSE_ID, GoalStatus.DRAFT, false);
        draft.setClosesAt(now.plusHours(5));
        goalRepository.saveAndFlush(draft);

        // 9. Excluded: non-OPEN status (CANCELLED)
        GoalEntity cancelled = buildGoal(COURSE_ID, GoalStatus.CANCELLED, false);
        cancelled.setClosesAt(now.plusHours(5));
        goalRepository.saveAndFlush(cancelled);

        List<Long> candidates = goalRepository.findCandidateClosingSoonGoalIds(now, threshold);

        assertEquals(2, candidates.size());
        assertEquals(List.of(eligibleInside.getId(), eligibleBoundary.getId()), candidates);
    }
}
