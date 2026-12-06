package ar.edu.utn.frc.tup.p4.services.restrictions;

import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.entities.ContentRestrictionCondition;
import ar.edu.utn.frc.tup.p4.entities.ContentRestrictionSet;
import ar.edu.utn.frc.tup.p4.entities.CohortGroup;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.entities.RestrictionOnUnmet;
import ar.edu.utn.frc.tup.p4.entities.RestrictionOperator;
import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.repositories.CohortGroupMemberRepository;
import ar.edu.utn.frc.tup.p4.repositories.ContentRestrictionSetRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseActivityRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.StudentActivityCompletionRepository;
import ar.edu.utn.frc.tup.p4.repositories.StudentSectionCompletionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;

@ExtendWith(MockitoExtension.class)
class SectionRestrictionEvaluatorTest {

    @Mock
    private ContentRestrictionSetRepository restrictionRepository;
    @Mock
    private EnrollmentRepository enrollmentRepository;
    @Mock
    private CohortGroupMemberRepository groupMemberRepository;
    @Mock
    private CourseActivityRepository activityRepository;
    @Mock
    private StudentActivityCompletionRepository completionRepository;
    @Mock
    private StudentSectionCompletionRepository sectionCompletionRepository;

    private SectionRestrictionEvaluator evaluator;
    private CourseSection target;
    private CourseSection required;
    private Enrollment enrollment;
    private UUID studentId;

    @BeforeEach
    void setUp() {
        evaluator = new SectionRestrictionEvaluator(restrictionRepository,
                enrollmentRepository, groupMemberRepository, activityRepository,
                completionRepository, sectionCompletionRepository);
        CourseCohort cohort = new CourseCohort();
        cohort.setId(UUID.randomUUID());
        target = section(cohort, "Unidad 2");
        required = section(cohort, "Unidad 1");
        studentId = UUID.randomUUID();
        enrollment = new Enrollment(cohort, studentId, "ROSTER_MATCH",
                EnrollmentStatus.VALIDATED, studentId);
        enrollment.setId(UUID.randomUUID());
        lenient().when(enrollmentRepository.findByCourseCohortIdAndStudentIdAndActiveTrue(
                cohort.getId(), studentId)).thenReturn(Optional.of(enrollment));
    }

    @Test
    void prerequisiteIsMetOnlyWhenEveryActiveActivityIsCompleted() {
        configure(RestrictionOnUnmet.LOCKED);
        when(activityRepository.countByCourseSectionIdAndActiveTrue(required.getId()))
                .thenReturn(2L);
        when(completionRepository.countCompletedActivities(required.getId(), enrollment.getId()))
                .thenReturn(1L, 2L);

        SectionAccessDecision blocked = evaluator.evaluate(target, studentId);
        SectionAccessDecision granted = evaluator.evaluate(target, studentId);

        assertFalse(blocked.allowed());
        assertTrue(blocked.reason().contains(required.getId().toString()));
        assertTrue(granted.allowed());
    }

    @Test
    void anEmptyPrerequisiteSectionDoesNotUnlockTheTarget() {
        configure(RestrictionOnUnmet.LOCKED);
        when(activityRepository.countByCourseSectionIdAndActiveTrue(required.getId()))
                .thenReturn(0L);

        assertFalse(evaluator.evaluate(target, studentId).allowed());
    }

    @Test
    void manualSectionCompletionUnlocksThePrerequisiteWithoutActivities() {
        configure(RestrictionOnUnmet.LOCKED);
        when(sectionCompletionRepository.existsByCourseSectionIdAndEnrollmentIdAndActiveTrue(
                required.getId(), enrollment.getId())).thenReturn(true);

        assertTrue(evaluator.evaluate(target, studentId).allowed());
    }

    @Test
    void hiddenPolicyReturnsNotFoundOnDirectAccess() {
        configure(RestrictionOnUnmet.HIDDEN);
        when(activityRepository.countByCourseSectionIdAndActiveTrue(required.getId()))
                .thenReturn(1L);

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> evaluator.assertAccessible(target, studentId));

        assertEquals(HttpStatus.NOT_FOUND, error.getStatusCode());
        assertEquals(CourseErrorCodeDto.COURSE_SECTION_NOT_FOUND, ((CourseException) error).getCode());
    }

    @Test
    void groupRestrictionGrantsOnlyStudentsWithAnActiveMembership() {
        CohortGroup group = new CohortGroup();
        group.setId(UUID.randomUUID());
        group.setCourseCohort(target.getCourseCohort());
        group.setActive(true);
        ContentRestrictionSet set = new ContentRestrictionSet(target, UUID.randomUUID());
        set.configure(RestrictionOperator.ALL, RestrictionOnUnmet.LOCKED, UUID.randomUUID());
        set.addCondition(ContentRestrictionCondition.group(group, 0, UUID.randomUUID()));
        when(restrictionRepository.findByCourseSectionIdAndActiveTrue(target.getId()))
                .thenReturn(Optional.of(set));
        when(groupMemberRepository.hasActiveMembershipInActiveGroup(group.getId(), enrollment.getId()))
                .thenReturn(false, true);

        assertFalse(evaluator.evaluate(target, studentId).allowed());
        assertTrue(evaluator.evaluate(target, studentId).allowed());
        verify(groupMemberRepository, times(2)).hasActiveMembershipInActiveGroup(
                group.getId(), enrollment.getId());
    }

    @Test
    void parentRestrictionLocksAnOtherwiseUnrestrictedSubsection() {
        target.setParentSection(required);
        configureParentGroupRestriction(RestrictionOnUnmet.LOCKED);

        SectionAccessDecision decision = evaluator.evaluateEffective(target, studentId);

        assertFalse(decision.allowed());
        assertEquals(RestrictionOnUnmet.LOCKED, decision.onUnmet());
    }

    @Test
    void hiddenParentMakesItsSubsectionDisappearOnDirectAccess() {
        target.setParentSection(required);
        configureParentGroupRestriction(RestrictionOnUnmet.HIDDEN);

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> evaluator.assertEffectivelyAccessible(target, studentId));

        assertEquals(HttpStatus.NOT_FOUND, error.getStatusCode());
        assertEquals(CourseErrorCodeDto.COURSE_SECTION_NOT_FOUND, ((CourseException) error).getCode());
    }

    @Test
    void evaluateEffectiveTerminatesOnACyclicParentChain() {
        target.setParentSection(required);
        required.setParentSection(target);

        SectionAccessDecision decision = evaluator.evaluateEffective(target, studentId);

        assertTrue(decision.allowed());
    }

    private void configure(RestrictionOnUnmet onUnmet) {
        ContentRestrictionSet set = new ContentRestrictionSet(target, UUID.randomUUID());
        set.configure(RestrictionOperator.ALL, onUnmet, UUID.randomUUID());
        set.addCondition(ContentRestrictionCondition.sectionCompleted(
                required, 0, UUID.randomUUID()));
        when(restrictionRepository.findByCourseSectionIdAndActiveTrue(target.getId()))
                .thenReturn(Optional.of(set));
    }

    private void configureParentGroupRestriction(RestrictionOnUnmet onUnmet) {
        CohortGroup group = new CohortGroup();
        group.setId(UUID.randomUUID());
        group.setCourseCohort(required.getCourseCohort());
        group.setActive(true);
        ContentRestrictionSet set = new ContentRestrictionSet(required, UUID.randomUUID());
        set.configure(RestrictionOperator.ALL, onUnmet, UUID.randomUUID());
        set.addCondition(ContentRestrictionCondition.group(group, 0, UUID.randomUUID()));
        when(restrictionRepository.findByCourseSectionIdAndActiveTrue(required.getId()))
                .thenReturn(Optional.of(set));
        when(restrictionRepository.findByCourseSectionIdAndActiveTrue(target.getId()))
                .thenReturn(Optional.empty());
        when(groupMemberRepository.hasActiveMembershipInActiveGroup(group.getId(), enrollment.getId()))
                .thenReturn(false);
    }

    @Test
    void evaluationWithoutValidatedEnrollmentFails() {
        when(enrollmentRepository.findByCourseCohortIdAndStudentIdAndActiveTrue(
                target.getCourseCohort().getId(), studentId)).thenReturn(Optional.empty());

        SectionAccessDecision decision = evaluator.evaluate(target, studentId);
        assertFalse(decision.allowed());
        assertEquals("A validated enrollment is required", decision.reason());
    }

    @Test
    void evaluationWithUnrestrictedSectionGrantsAccess() {
        when(restrictionRepository.findByCourseSectionIdAndActiveTrue(target.getId()))
                .thenReturn(Optional.empty());

        SectionAccessDecision decision = evaluator.evaluate(target, studentId);
        assertTrue(decision.allowed());
    }

    @Test
    void dateRestrictionEvaluatesCorrectly() {
        java.time.OffsetDateTime now = java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC);
        ContentRestrictionSet set = new ContentRestrictionSet(target, UUID.randomUUID());
        set.configure(RestrictionOperator.ALL, RestrictionOnUnmet.LOCKED, UUID.randomUUID());

        // Condition open now
        ContentRestrictionCondition condOpen = ContentRestrictionCondition.date(
                now.minusDays(1), now.plusDays(1), 0, UUID.randomUUID());
        set.addCondition(condOpen);
        when(restrictionRepository.findByCourseSectionIdAndActiveTrue(target.getId()))
                .thenReturn(Optional.of(set));

        assertTrue(evaluator.evaluate(target, studentId).allowed());

        // Condition in the future
        ContentRestrictionSet setFuture = new ContentRestrictionSet(target, UUID.randomUUID());
        setFuture.configure(RestrictionOperator.ALL, RestrictionOnUnmet.LOCKED, UUID.randomUUID());
        setFuture.addCondition(ContentRestrictionCondition.date(
                now.plusDays(1), now.plusDays(2), 0, UUID.randomUUID()));
        when(restrictionRepository.findByCourseSectionIdAndActiveTrue(target.getId()))
                .thenReturn(Optional.of(setFuture));

        assertFalse(evaluator.evaluate(target, studentId).allowed());

        // Condition in the past
        ContentRestrictionSet setPast = new ContentRestrictionSet(target, UUID.randomUUID());
        setPast.configure(RestrictionOperator.ALL, RestrictionOnUnmet.LOCKED, UUID.randomUUID());
        setPast.addCondition(ContentRestrictionCondition.date(
                now.minusDays(2), now.minusDays(1), 0, UUID.randomUUID()));
        when(restrictionRepository.findByCourseSectionIdAndActiveTrue(target.getId()))
                .thenReturn(Optional.of(setPast));

        assertFalse(evaluator.evaluate(target, studentId).allowed());
    }

    @Test
    void anyOperatorGrantsAccessIfAtLeastOneConditionMet() {
        CohortGroup group = new CohortGroup();
        group.setId(UUID.randomUUID());
        group.setCourseCohort(target.getCourseCohort());
        group.setActive(true);

        java.time.OffsetDateTime now = java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC);
        ContentRestrictionSet set = new ContentRestrictionSet(target, UUID.randomUUID());
        set.configure(RestrictionOperator.ANY, RestrictionOnUnmet.LOCKED, UUID.randomUUID());
        // Date condition is unmet (in future)
        set.addCondition(ContentRestrictionCondition.date(now.plusDays(1), now.plusDays(2), 0, UUID.randomUUID()));
        // Group condition is met
        set.addCondition(ContentRestrictionCondition.group(group, 1, UUID.randomUUID()));

        when(restrictionRepository.findByCourseSectionIdAndActiveTrue(target.getId()))
                .thenReturn(Optional.of(set));
        when(groupMemberRepository.hasActiveMembershipInActiveGroup(group.getId(), enrollment.getId()))
                .thenReturn(true);

        assertTrue(evaluator.evaluate(target, studentId).allowed());
    }

    @Test
    void allOperatorWithTwoGroupsAndDateAllowsStudentInOneGroupWithinDate() {
        CohortGroup groupA = new CohortGroup();
        groupA.setId(UUID.randomUUID());
        groupA.setCourseCohort(target.getCourseCohort());
        groupA.setActive(true);

        CohortGroup groupB = new CohortGroup();
        groupB.setId(UUID.randomUUID());
        groupB.setCourseCohort(target.getCourseCohort());
        groupB.setActive(true);

        java.time.OffsetDateTime now = java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC);
        ContentRestrictionSet set = new ContentRestrictionSet(target, UUID.randomUUID());
        set.configure(RestrictionOperator.ALL, RestrictionOnUnmet.LOCKED, UUID.randomUUID());
        set.addCondition(ContentRestrictionCondition.group(groupA, 0, UUID.randomUUID()));
        set.addCondition(ContentRestrictionCondition.group(groupB, 1, UUID.randomUUID()));
        set.addCondition(ContentRestrictionCondition.date(now.minusDays(1), now.plusDays(1), 2, UUID.randomUUID()));

        when(restrictionRepository.findByCourseSectionIdAndActiveTrue(target.getId()))
                .thenReturn(Optional.of(set));

        when(groupMemberRepository.hasActiveMembershipInActiveGroup(groupA.getId(), enrollment.getId()))
                .thenReturn(true);
        assertTrue(evaluator.evaluate(target, studentId).allowed());

        when(groupMemberRepository.hasActiveMembershipInActiveGroup(groupA.getId(), enrollment.getId()))
                .thenReturn(false);
        when(groupMemberRepository.hasActiveMembershipInActiveGroup(groupB.getId(), enrollment.getId()))
                .thenReturn(true);
        assertTrue(evaluator.evaluate(target, studentId).allowed());
    }

    @Test
    void allOperatorWithTwoGroupsAndDateBlocksStudentOutOfDate() {
        CohortGroup groupA = new CohortGroup();
        groupA.setId(UUID.randomUUID());
        groupA.setCourseCohort(target.getCourseCohort());
        groupA.setActive(true);

        CohortGroup groupB = new CohortGroup();
        groupB.setId(UUID.randomUUID());
        groupB.setCourseCohort(target.getCourseCohort());
        groupB.setActive(true);

        java.time.OffsetDateTime now = java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC);
        ContentRestrictionSet set = new ContentRestrictionSet(target, UUID.randomUUID());
        set.configure(RestrictionOperator.ALL, RestrictionOnUnmet.LOCKED, UUID.randomUUID());
        set.addCondition(ContentRestrictionCondition.group(groupA, 0, UUID.randomUUID()));
        set.addCondition(ContentRestrictionCondition.group(groupB, 1, UUID.randomUUID()));
        set.addCondition(ContentRestrictionCondition.date(now.plusDays(1), now.plusDays(2), 2, UUID.randomUUID()));

        when(restrictionRepository.findByCourseSectionIdAndActiveTrue(target.getId()))
                .thenReturn(Optional.of(set));
        when(groupMemberRepository.hasActiveMembershipInActiveGroup(groupA.getId(), enrollment.getId()))
                .thenReturn(true);

        SectionAccessDecision decision = evaluator.evaluate(target, studentId);
        assertFalse(decision.allowed());
    }

    @Test
    void allOperatorWithTwoGroupsAndDateBlocksStudentNotInAnyGroup() {
        CohortGroup groupA = new CohortGroup();
        groupA.setId(UUID.randomUUID());
        groupA.setCourseCohort(target.getCourseCohort());
        groupA.setActive(true);

        CohortGroup groupB = new CohortGroup();
        groupB.setId(UUID.randomUUID());
        groupB.setCourseCohort(target.getCourseCohort());
        groupB.setActive(true);

        java.time.OffsetDateTime now = java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC);
        ContentRestrictionSet set = new ContentRestrictionSet(target, UUID.randomUUID());
        set.configure(RestrictionOperator.ALL, RestrictionOnUnmet.LOCKED, UUID.randomUUID());
        set.addCondition(ContentRestrictionCondition.group(groupA, 0, UUID.randomUUID()));
        set.addCondition(ContentRestrictionCondition.group(groupB, 1, UUID.randomUUID()));
        set.addCondition(ContentRestrictionCondition.date(now.minusDays(1), now.plusDays(1), 2, UUID.randomUUID()));

        when(restrictionRepository.findByCourseSectionIdAndActiveTrue(target.getId()))
                .thenReturn(Optional.of(set));
        when(groupMemberRepository.hasActiveMembershipInActiveGroup(groupA.getId(), enrollment.getId()))
                .thenReturn(false);
        when(groupMemberRepository.hasActiveMembershipInActiveGroup(groupB.getId(), enrollment.getId()))
                .thenReturn(false);

        SectionAccessDecision decision = evaluator.evaluate(target, studentId);
        assertFalse(decision.allowed());
        assertEquals("The section access restrictions are not met", decision.reason());
    }

    @Test
    void anyOperatorWithTwoGroupsAndDateAllowsStudentInOneGroupOutOfDate() {
        CohortGroup groupA = new CohortGroup();
        groupA.setId(UUID.randomUUID());
        groupA.setCourseCohort(target.getCourseCohort());
        groupA.setActive(true);

        CohortGroup groupB = new CohortGroup();
        groupB.setId(UUID.randomUUID());
        groupB.setCourseCohort(target.getCourseCohort());
        groupB.setActive(true);

        java.time.OffsetDateTime now = java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC);
        ContentRestrictionSet set = new ContentRestrictionSet(target, UUID.randomUUID());
        set.configure(RestrictionOperator.ANY, RestrictionOnUnmet.LOCKED, UUID.randomUUID());
        set.addCondition(ContentRestrictionCondition.group(groupA, 0, UUID.randomUUID()));
        set.addCondition(ContentRestrictionCondition.group(groupB, 1, UUID.randomUUID()));
        set.addCondition(ContentRestrictionCondition.date(now.plusDays(1), now.plusDays(2), 2, UUID.randomUUID()));

        when(restrictionRepository.findByCourseSectionIdAndActiveTrue(target.getId()))
                .thenReturn(Optional.of(set));
        when(groupMemberRepository.hasActiveMembershipInActiveGroup(groupA.getId(), enrollment.getId()))
                .thenReturn(true);

        assertTrue(evaluator.evaluate(target, studentId).allowed());
    }

    @Test
    void anyOperatorWithTwoGroupsAndDateBlocksStudentOutOfDateAndNotInAnyGroup() {
        CohortGroup groupA = new CohortGroup();
        groupA.setId(UUID.randomUUID());
        groupA.setCourseCohort(target.getCourseCohort());
        groupA.setActive(true);

        CohortGroup groupB = new CohortGroup();
        groupB.setId(UUID.randomUUID());
        groupB.setCourseCohort(target.getCourseCohort());
        groupB.setActive(true);

        java.time.OffsetDateTime now = java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC);
        ContentRestrictionSet set = new ContentRestrictionSet(target, UUID.randomUUID());
        set.configure(RestrictionOperator.ANY, RestrictionOnUnmet.LOCKED, UUID.randomUUID());
        set.addCondition(ContentRestrictionCondition.group(groupA, 0, UUID.randomUUID()));
        set.addCondition(ContentRestrictionCondition.group(groupB, 1, UUID.randomUUID()));
        set.addCondition(ContentRestrictionCondition.date(now.plusDays(1), now.plusDays(2), 2, UUID.randomUUID()));

        when(restrictionRepository.findByCourseSectionIdAndActiveTrue(target.getId()))
                .thenReturn(Optional.of(set));
        when(groupMemberRepository.hasActiveMembershipInActiveGroup(groupA.getId(), enrollment.getId()))
                .thenReturn(false);
        when(groupMemberRepository.hasActiveMembershipInActiveGroup(groupB.getId(), enrollment.getId()))
                .thenReturn(false);

        assertFalse(evaluator.evaluate(target, studentId).allowed());
    }

    @Test
    void assertAccessibleThrowsForbiddenWhenLocked() {
        configure(RestrictionOnUnmet.LOCKED);
        when(activityRepository.countByCourseSectionIdAndActiveTrue(required.getId()))
                .thenReturn(1L);

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> evaluator.assertAccessible(target, studentId));
        assertEquals(HttpStatus.FORBIDDEN, error.getStatusCode());
        assertEquals(CourseErrorCodeDto.COURSE_SECTION_LOCKED, ((CourseException) error).getCode());
    }

    @Test
    void assertAccessibleDoesNotThrowWhenGranted() {
        when(restrictionRepository.findByCourseSectionIdAndActiveTrue(target.getId()))
                .thenReturn(Optional.empty());

        evaluator.assertAccessible(target, studentId);
    }

    @Test
    void evaluateEffectiveReturnsHiddenWhenSectionInactiveOrInvisible() {
        target.setActive(false);
        SectionAccessDecision decision = evaluator.evaluateEffective(target, studentId);
        assertFalse(decision.allowed());
        assertEquals(RestrictionOnUnmet.HIDDEN, decision.onUnmet());

        target.setActive(true);
        target.setVisible(false);
        SectionAccessDecision decision2 = evaluator.evaluateEffective(target, studentId);
        assertFalse(decision2.allowed());
        assertEquals(RestrictionOnUnmet.HIDDEN, decision2.onUnmet());
    }

    @Test
    void assertEffectivelyAccessibleThrowsForbiddenWhenLocked() {
        target.setParentSection(required);
        configureParentGroupRestriction(RestrictionOnUnmet.LOCKED);

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> evaluator.assertEffectivelyAccessible(target, studentId));
        assertEquals(HttpStatus.FORBIDDEN, error.getStatusCode());
        assertEquals(CourseErrorCodeDto.COURSE_SECTION_LOCKED, ((CourseException) error).getCode());
    }

    @Test
    void assertEffectivelyAccessibleDoesNotThrowWhenGranted() {
        when(restrictionRepository.findByCourseSectionIdAndActiveTrue(target.getId()))
                .thenReturn(Optional.empty());

        evaluator.assertEffectivelyAccessible(target, studentId);
    }

    @Test
    void unmetVisibleCompletionPrerequisitesReturnsExpectedPrerequisites() {
        configure(RestrictionOnUnmet.LOCKED);
        when(activityRepository.countByCourseSectionIdAndActiveTrue(required.getId()))
                .thenReturn(1L);
        when(completionRepository.countCompletedActivities(required.getId(), enrollment.getId()))
                .thenReturn(0L);
        when(restrictionRepository.findByCourseSectionIdAndActiveTrue(required.getId()))
                .thenReturn(Optional.empty());

        java.util.List<CourseSection> prereqs = evaluator.unmetVisibleCompletionPrerequisites(target, studentId);
        assertEquals(1, prereqs.size());
        assertEquals(required.getId(), prereqs.get(0).getId());

        // Without enrollment
        when(enrollmentRepository.findByCourseCohortIdAndStudentIdAndActiveTrue(
                target.getCourseCohort().getId(), studentId)).thenReturn(Optional.empty());
        assertTrue(evaluator.unmetVisibleCompletionPrerequisites(target, studentId).isEmpty());
    }

    private CourseSection section(CourseCohort cohort, String title) {
        CourseSection section = new CourseSection(cohort, title, null, 0);
        section.setId(UUID.randomUUID());
        section.setVisible(true);
        return section;
    }
}
