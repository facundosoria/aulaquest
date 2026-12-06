package ar.edu.utn.frc.tup.p4.services.restrictions;

import ar.edu.utn.frc.tup.p4.entities.CohortGroup;
import ar.edu.utn.frc.tup.p4.entities.ContentRestrictionCondition;
import ar.edu.utn.frc.tup.p4.entities.ContentRestrictionSet;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseActivity;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import ar.edu.utn.frc.tup.p4.entities.RestrictionConditionType;
import ar.edu.utn.frc.tup.p4.entities.RestrictionOnUnmet;
import ar.edu.utn.frc.tup.p4.entities.RestrictionOperator;
import ar.edu.utn.frc.tup.p4.repositories.CohortGroupRepository;
import ar.edu.utn.frc.tup.p4.repositories.ContentRestrictionSetRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseActivityRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseSectionRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.SectionAccessPolicy;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseSectionAvailabilityChanged;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SectionRestrictionServiceTest {

    @Mock
    private CourseSectionRepository courseSectionRepository;

    @Mock
    private ContentRestrictionSetRepository restrictionSetRepository;

    @Mock
    private CohortGroupRepository cohortGroupRepository;

    @Mock
    private CourseActivityRepository courseActivityRepository;

    @Mock
    private SectionAccessPolicy accessPolicy;

    @Mock
    private CurrentUserProvider currentUserProvider;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    private SectionRestrictionService service;

    private UUID sectionId;
    private UUID cohortId;
    private UUID actor;
    private CourseSection section;

    @BeforeEach
    void setUp() {
        service = new SectionRestrictionService(courseSectionRepository,
                restrictionSetRepository, cohortGroupRepository,
                courseActivityRepository, accessPolicy, currentUserProvider, eventPublisher);
        sectionId = UUID.randomUUID();
        cohortId = UUID.randomUUID();
        actor = UUID.randomUUID();
        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);
        section = new CourseSection();
        section.setId(sectionId);
        section.setCourseCohort(cohort);
        section.setActive(true);
        lenient().when(courseSectionRepository.findByIdAndActiveTrue(sectionId))
                .thenReturn(Optional.of(section));
        lenient().when(currentUserProvider.getUserId()).thenReturn(actor);
    }

    @Test
    void getReturnsUnrestrictedDefaultForAuthorizedTeacher() {
        when(accessPolicy.isTeacherViewer(cohortId, actor)).thenReturn(true);
        when(restrictionSetRepository.findByCourseSectionIdAndActiveTrue(sectionId))
                .thenReturn(Optional.empty());

        ContentRestrictionSet result = service.get(sectionId);

        assertEquals(RestrictionOperator.ALL, result.getOperator());
        assertEquals(RestrictionOnUnmet.LOCKED, result.getOnUnmet());
        assertTrue(result.getActiveConditions().isEmpty());
        verify(restrictionSetRepository, never()).save(any());
    }

    @Test
    void getRejectsAStudentEvenWhenTheSectionExists() {
        when(accessPolicy.isTeacherViewer(cohortId, actor)).thenReturn(false);

        ResponseStatusException error = assertThrows(
                ResponseStatusException.class, () -> service.get(sectionId));

        assertEquals(HttpStatus.FORBIDDEN, error.getStatusCode());
        verify(restrictionSetRepository, never())
                .findByCourseSectionIdAndActiveTrue(any());
    }

    @Test
    void replacePersistsDateAndSameCohortGroupInOneAggregate() {
        UUID groupId = UUID.randomUUID();
        CohortGroup group = group(groupId, cohortId);
        RestrictionConfigurationCommand command = new RestrictionConfigurationCommand(
                RestrictionOperator.ALL,
                RestrictionOnUnmet.HIDDEN,
                List.of(
                        new RestrictionConditionCommand(
                                RestrictionConditionType.DATE,
                                OffsetDateTime.parse("2026-10-01T09:00:00-03:00"),
                                OffsetDateTime.parse("2026-10-08T18:00:00-03:00"), null),
                        new RestrictionConditionCommand(
                                RestrictionConditionType.GROUP, null, null, groupId)));
        when(cohortGroupRepository.findAllByIdInAndActiveTrue(any()))
                .thenReturn(List.of(group));
        when(restrictionSetRepository.findByCourseSectionIdAndActiveTrue(sectionId))
                .thenReturn(Optional.empty());
        when(restrictionSetRepository.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
        when(restrictionSetRepository.save(any())).thenAnswer(call -> call.getArgument(0));

        ContentRestrictionSet result = service.replace(sectionId, command);

        assertEquals(RestrictionOperator.ALL, result.getOperator());
        assertEquals(RestrictionOnUnmet.HIDDEN, result.getOnUnmet());
        assertEquals(2, result.getActiveConditions().size());
        assertEquals(groupId, result.getActiveConditions().get(1).getCohortGroup().getId());
        assertEquals(actor, result.getLastUpdatedUser());
        verify(accessPolicy).assertCanWrite(cohortId, actor);
    }

    @Test
    void replaceDeactivatesOldConditionsAndAllowsAnEmptySet() {
        ContentRestrictionSet existing = new ContentRestrictionSet(section, actor);
        ContentRestrictionCondition old = ContentRestrictionCondition.date(
                OffsetDateTime.parse("2026-10-01T09:00:00-03:00"), null, 0, actor);
        existing.addCondition(old);
        when(restrictionSetRepository.findByCourseSectionIdAndActiveTrue(sectionId))
                .thenReturn(Optional.of(existing));
        when(restrictionSetRepository.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
        when(restrictionSetRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        RestrictionConfigurationCommand command = new RestrictionConfigurationCommand(
                RestrictionOperator.ANY, RestrictionOnUnmet.LOCKED, List.of());

        ContentRestrictionSet result = service.replace(sectionId, command);

        assertFalse(old.isActive());
        assertTrue(result.getActiveConditions().isEmpty());
        assertEquals(RestrictionOperator.ANY, result.getOperator());
    }

    @Test
    void replaceAllowsMultipleDifferentGroups() {
        UUID groupAId = UUID.randomUUID();
        UUID groupBId = UUID.randomUUID();
        CohortGroup groupA = group(groupAId, cohortId);
        CohortGroup groupB = group(groupBId, cohortId);

        RestrictionConfigurationCommand command = new RestrictionConfigurationCommand(
                RestrictionOperator.ALL,
                RestrictionOnUnmet.LOCKED,
                List.of(
                        new RestrictionConditionCommand(
                                RestrictionConditionType.GROUP, null, null, groupAId),
                        new RestrictionConditionCommand(
                                RestrictionConditionType.GROUP, null, null, groupBId)));

        when(cohortGroupRepository.findAllByIdInAndActiveTrue(any()))
                .thenReturn(List.of(groupA, groupB));
        when(restrictionSetRepository.findByCourseSectionIdAndActiveTrue(sectionId))
                .thenReturn(Optional.empty());
        when(restrictionSetRepository.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
        when(restrictionSetRepository.save(any())).thenAnswer(call -> call.getArgument(0));

        ContentRestrictionSet result = service.replace(sectionId, command);

        assertEquals(2, result.getActiveConditions().size());
        assertEquals(groupAId, result.getActiveConditions().get(0).getCohortGroup().getId());
        assertEquals(groupBId, result.getActiveConditions().get(1).getCohortGroup().getId());
    }

    @Test
    void replaceRejectsDuplicateGroupConditionsWithBadRequest() {
        UUID groupId = UUID.randomUUID();
        RestrictionConfigurationCommand command = new RestrictionConfigurationCommand(
                RestrictionOperator.ALL,
                RestrictionOnUnmet.LOCKED,
                List.of(
                        new RestrictionConditionCommand(
                                RestrictionConditionType.GROUP, null, null, groupId),
                        new RestrictionConditionCommand(
                                RestrictionConditionType.GROUP, null, null, groupId)));

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> service.replace(sectionId, command));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        assertTrue(error.getReason().contains("duplicate GROUP condition"));
        verify(restrictionSetRepository, never()).save(any());
    }

    @Test
    void invalidDateIsRejectedBeforeExistingConfigurationIsLoadedOrSaved() {
        RestrictionConfigurationCommand command = new RestrictionConfigurationCommand(
                RestrictionOperator.ALL,
                RestrictionOnUnmet.LOCKED,
                List.of(new RestrictionConditionCommand(
                        RestrictionConditionType.DATE,
                        OffsetDateTime.parse("2026-10-08T18:00:00-03:00"),
                        OffsetDateTime.parse("2026-10-01T09:00:00-03:00"), null)));

        ResponseStatusException error = assertThrows(
                ResponseStatusException.class, () -> service.replace(sectionId, command));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        verify(restrictionSetRepository, never())
                .findByCourseSectionIdAndActiveTrue(any());
        verify(restrictionSetRepository, never()).save(any());
    }

    @Test
    void rejectsMissingForeignAndMalformedGroupConditions() {
        UUID groupId = UUID.randomUUID();
        RestrictionConfigurationCommand missingGroup = groupCommand(groupId, null, null);
        when(cohortGroupRepository.findAllByIdInAndActiveTrue(any()))
                .thenReturn(List.of());
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> service.replace(sectionId, missingGroup)).getStatusCode());

        CohortGroup foreign = group(groupId, UUID.randomUUID());
        when(cohortGroupRepository.findAllByIdInAndActiveTrue(any()))
                .thenReturn(List.of(foreign));
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> service.replace(sectionId, missingGroup)).getStatusCode());

        RestrictionConfigurationCommand malformed = groupCommand(
                groupId, OffsetDateTime.now(), null);
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> service.replace(sectionId, malformed)).getStatusCode());
    }

    @Test
    void rejectsNullFieldsAndMoreThanTenConditions() {
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> service.replace(sectionId, null)).getStatusCode());
        RestrictionConfigurationCommand missingFields =
                new RestrictionConfigurationCommand(null, null, null);
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> service.replace(sectionId, missingFields)).getStatusCode());

        List<RestrictionConditionCommand> conditions = new ArrayList<>();
        for (int index = 0; index <= SectionRestrictionService.MAX_CONDITIONS; index++) {
            conditions.add(new RestrictionConditionCommand(
                    RestrictionConditionType.DATE, OffsetDateTime.now(), null, null));
        }
        RestrictionConfigurationCommand tooMany = new RestrictionConfigurationCommand(
                RestrictionOperator.ALL, RestrictionOnUnmet.LOCKED, conditions);
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> service.replace(sectionId, tooMany)).getStatusCode());
    }

    @Test
    void rejectsCircularSectionPrerequisites() {
        CourseSection required = new CourseSection(
                section.getCourseCohort(), "Required", null, 0);
        required.setId(UUID.randomUUID());
        ContentRestrictionSet requiredRestrictions =
                new ContentRestrictionSet(required, actor);
        requiredRestrictions.addCondition(ContentRestrictionCondition
                .sectionCompleted(section, 0, actor));
        when(courseSectionRepository.findAllById(any()))
                .thenReturn(List.of(required));
        when(restrictionSetRepository
                .findByCourseSectionCourseCohortIdAndActiveTrue(cohortId))
                .thenReturn(List.of(requiredRestrictions));
        RestrictionConfigurationCommand command = new RestrictionConfigurationCommand(
                RestrictionOperator.ALL, RestrictionOnUnmet.LOCKED,
                List.of(new RestrictionConditionCommand(
                        RestrictionConditionType.SECTION_COMPLETED,
                        null, null, null, required.getId())));

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> service.replace(sectionId, command));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        assertTrue(error.getReason().contains("cycle"));
        verify(restrictionSetRepository, never()).save(any());
    }

    @Test
    void replaceForActivityPersistsConfigurationOwnedByTheActivity() {
        UUID activityId = UUID.randomUUID();
        CourseActivity activity = new CourseActivity(
                section, "Quiz", null, 0, List.of());
        activity.setId(activityId);
        when(courseActivityRepository.findByIdAndActiveTrue(activityId))
                .thenReturn(Optional.of(activity));
        when(restrictionSetRepository.findByCourseActivityIdAndActiveTrue(activityId))
                .thenReturn(Optional.empty());
        when(restrictionSetRepository.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
        when(restrictionSetRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        RestrictionConfigurationCommand command = new RestrictionConfigurationCommand(
                RestrictionOperator.ANY,
                RestrictionOnUnmet.HIDDEN,
                List.of(new RestrictionConditionCommand(
                        RestrictionConditionType.DATE,
                        OffsetDateTime.parse("2026-10-01T09:00:00-03:00"),
                        OffsetDateTime.parse("2026-10-08T18:00:00-03:00"), null)));

        ContentRestrictionSet result = service.replaceForActivity(activityId, command);

        assertEquals(activityId, result.getCourseActivity().getId());
        assertEquals(RestrictionOperator.ANY, result.getOperator());
        assertEquals(RestrictionOnUnmet.HIDDEN, result.getOnUnmet());
        assertEquals(1, result.getActiveConditions().size());
        verify(accessPolicy).assertCanWrite(cohortId, actor);
        verify(restrictionSetRepository, never())
                .findByCourseSectionIdAndActiveTrue(any());
    }

    @Test
    void replaceForActivityRejectsMissingActivityAndUnauthorizedWriter() {
        UUID missingId = UUID.randomUUID();
        when(courseActivityRepository.findByIdAndActiveTrue(missingId))
                .thenReturn(Optional.empty());
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ResponseStatusException.class,
                () -> service.replaceForActivity(missingId, emptyCommand())).getStatusCode());

        UUID activityId = UUID.randomUUID();
        CourseActivity activity = new CourseActivity(
                section, "Quiz", null, 0, List.of());
        activity.setId(activityId);
        when(courseActivityRepository.findByIdAndActiveTrue(activityId))
                .thenReturn(Optional.of(activity));
        org.mockito.Mockito.doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN))
                .when(accessPolicy).assertCanWrite(cohortId, actor);

        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> service.replaceForActivity(activityId, emptyCommand())).getStatusCode());
        verify(restrictionSetRepository, never()).save(any());
    }

    @Test
    void replaceForActivityRejectsRequiringItsOwnSection() {
        UUID activityId = UUID.randomUUID();
        CourseActivity activity = new CourseActivity(
                section, "Quiz", null, 0, List.of());
        activity.setId(activityId);
        when(courseActivityRepository.findByIdAndActiveTrue(activityId))
                .thenReturn(Optional.of(activity));
        when(courseSectionRepository.findAllById(any()))
                .thenReturn(List.of(section));
        RestrictionConfigurationCommand command = new RestrictionConfigurationCommand(
                RestrictionOperator.ALL, RestrictionOnUnmet.LOCKED,
                List.of(new RestrictionConditionCommand(
                        RestrictionConditionType.SECTION_COMPLETED,
                        null, null, null, sectionId)));

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> service.replaceForActivity(activityId, command));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        assertTrue(error.getReason().contains("own section"));
        verify(restrictionSetRepository, never()).save(any());
    }

    @Test
    void getEffectiveReturnsTheChainFromTheSectionUpToTheRoot() {
        CourseSection parent = new CourseSection(
                section.getCourseCohort(), "Parent", null, 0);
        parent.setId(UUID.randomUUID());
        section.setParentSection(parent);
        ContentRestrictionSet ownSet = new ContentRestrictionSet(section, actor);
        ownSet.addCondition(ContentRestrictionCondition.date(
                OffsetDateTime.parse("2026-10-01T09:00:00-03:00"), null, 0, actor));
        when(restrictionSetRepository.findByCourseSectionIdAndActiveTrue(sectionId))
                .thenReturn(Optional.of(ownSet));
        when(restrictionSetRepository.findByCourseSectionIdAndActiveTrue(parent.getId()))
                .thenReturn(Optional.empty());
        when(currentUserProvider.hasAuthority(any())).thenReturn(true);

        List<ContentRestrictionSet> chain = service.getEffective(sectionId);

        assertEquals(2, chain.size());
        assertEquals(sectionId, chain.get(0).getCourseSection().getId());
        assertEquals(1, chain.get(0).getActiveConditions().size());
        assertEquals(parent.getId(), chain.get(1).getCourseSection().getId());
        assertTrue(chain.get(1).getActiveConditions().isEmpty());
    }

    @Test
    void getEffectiveRejectsReadersWithoutScopeOrTeachingMembership() {
        when(currentUserProvider.hasAuthority(any())).thenReturn(false);
        when(accessPolicy.isTeacherViewer(cohortId, actor)).thenReturn(false);

        ResponseStatusException error = assertThrows(
                ResponseStatusException.class, () -> service.getEffective(sectionId));

        assertEquals(HttpStatus.FORBIDDEN, error.getStatusCode());
        verify(restrictionSetRepository, never())
                .findByCourseSectionIdAndActiveTrue(any());
    }

    @Test
    void getEffectiveTerminatesOnACyclicParentChain() {
        CourseSection parent = new CourseSection(
                section.getCourseCohort(), "Parent", null, 0);
        parent.setId(UUID.randomUUID());
        section.setParentSection(parent);
        parent.setParentSection(section);
        when(currentUserProvider.hasAuthority(any())).thenReturn(true);
        when(restrictionSetRepository.findByCourseSectionIdAndActiveTrue(any()))
                .thenReturn(Optional.empty());

        List<ContentRestrictionSet> chain = service.getEffective(sectionId);

        assertEquals(2, chain.size());
        assertEquals(sectionId, chain.get(0).getCourseSection().getId());
        assertEquals(parent.getId(), chain.get(1).getCourseSection().getId());
    }

    @Test
    void getEffectiveStopsWalkingAtTheDocumentedAncestorDepthCap() {
        CourseSection cursor = section;
        for (int level = 0; level < 12; level++) {
            CourseSection ancestor = new CourseSection(
                    section.getCourseCohort(), "Level " + level, null, 0);
            ancestor.setId(UUID.randomUUID());
            cursor.setParentSection(ancestor);
            cursor = ancestor;
        }
        when(currentUserProvider.hasAuthority(any())).thenReturn(true);
        when(restrictionSetRepository.findByCourseSectionIdAndActiveTrue(any()))
                .thenReturn(Optional.empty());

        List<ContentRestrictionSet> chain = service.getEffective(sectionId);

        assertEquals(10, chain.size());
        assertEquals(sectionId, chain.get(0).getCourseSection().getId());
    }

    private RestrictionConfigurationCommand emptyCommand() {
        return new RestrictionConfigurationCommand(
                RestrictionOperator.ALL, RestrictionOnUnmet.LOCKED, List.of());
    }

    private RestrictionConfigurationCommand groupCommand(
            UUID groupId, OffsetDateTime from, OffsetDateTime until) {
        return new RestrictionConfigurationCommand(
                RestrictionOperator.ALL,
                RestrictionOnUnmet.LOCKED,
                List.of(new RestrictionConditionCommand(
                        RestrictionConditionType.GROUP, from, until, groupId)));
    }

    private CohortGroup group(UUID groupId, UUID ownerCohortId) {
        CourseCohort owner = new CourseCohort();
        owner.setId(ownerCohortId);
        CohortGroup group = new CohortGroup();
        group.setId(groupId);
        group.setCourseCohort(owner);
        group.setActive(true);
        return group;
    }

    @Test
    void replaceEmitsSectionAvailabilityChangedWhenDateConditionAdded() {
        OffsetDateTime from = OffsetDateTime.parse("2026-11-08T10:00:00Z");
        OffsetDateTime until = OffsetDateTime.parse("2026-11-08T12:00:00Z");
        RestrictionConfigurationCommand command = new RestrictionConfigurationCommand(
                RestrictionOperator.ALL,
                RestrictionOnUnmet.HIDDEN,
                List.of(new RestrictionConditionCommand(RestrictionConditionType.DATE, from, until, null)));

        when(restrictionSetRepository.findByCourseSectionIdAndActiveTrue(sectionId))
                .thenReturn(Optional.empty());
        when(restrictionSetRepository.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
        when(restrictionSetRepository.save(any())).thenAnswer(call -> call.getArgument(0));

        service.replace(sectionId, command);

        ArgumentCaptor<CourseSectionAvailabilityChanged> captor =
                ArgumentCaptor.forClass(CourseSectionAvailabilityChanged.class);
        verify(eventPublisher).publishEvent(captor.capture());
        CourseSectionAvailabilityChanged payload = captor.getValue();
        assertEquals(cohortId, payload.courseCohortId());
        assertEquals(sectionId, payload.sectionId());
        assertEquals(from.toInstant(), payload.availableFrom());
        assertEquals(until.toInstant(), payload.availableUntil());
        org.junit.jupiter.api.Assertions.assertNotNull(payload.changedAt());
    }

    @Test
    void replaceEmitsSectionAvailabilityChangedWhenDateConditionRemoved() {
        ContentRestrictionSet existing = new ContentRestrictionSet(section, actor);
        ContentRestrictionCondition oldDate = ContentRestrictionCondition.date(
                OffsetDateTime.parse("2026-11-08T10:00:00Z"),
                OffsetDateTime.parse("2026-11-08T12:00:00Z"), 0, actor);
        existing.addCondition(oldDate);

        when(restrictionSetRepository.findByCourseSectionIdAndActiveTrue(sectionId))
                .thenReturn(Optional.of(existing));
        when(restrictionSetRepository.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
        when(restrictionSetRepository.save(any())).thenAnswer(call -> call.getArgument(0));

        RestrictionConfigurationCommand command = new RestrictionConfigurationCommand(
                RestrictionOperator.ALL, RestrictionOnUnmet.LOCKED, List.of());

        service.replace(sectionId, command);

        ArgumentCaptor<CourseSectionAvailabilityChanged> captor =
                ArgumentCaptor.forClass(CourseSectionAvailabilityChanged.class);
        verify(eventPublisher).publishEvent(captor.capture());
        CourseSectionAvailabilityChanged payload = captor.getValue();
        assertEquals(cohortId, payload.courseCohortId());
        assertEquals(sectionId, payload.sectionId());
        org.junit.jupiter.api.Assertions.assertNull(payload.availableFrom());
        org.junit.jupiter.api.Assertions.assertNull(payload.availableUntil());
    }

    @Test
    void replaceDoesNotEmitEventWhenDatesUnchanged() {
        OffsetDateTime from = OffsetDateTime.parse("2026-11-08T10:00:00Z");
        OffsetDateTime until = OffsetDateTime.parse("2026-11-08T12:00:00Z");
        ContentRestrictionSet existing = new ContentRestrictionSet(section, actor);
        ContentRestrictionCondition oldDate = ContentRestrictionCondition.date(from, until, 0, actor);
        existing.addCondition(oldDate);

        when(restrictionSetRepository.findByCourseSectionIdAndActiveTrue(sectionId))
                .thenReturn(Optional.of(existing));
        when(restrictionSetRepository.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
        when(restrictionSetRepository.save(any())).thenAnswer(call -> call.getArgument(0));

        RestrictionConfigurationCommand command = new RestrictionConfigurationCommand(
                RestrictionOperator.ALL,
                RestrictionOnUnmet.LOCKED,
                List.of(new RestrictionConditionCommand(RestrictionConditionType.DATE, from, until, null)));

        service.replace(sectionId, command);

        verify(eventPublisher, never()).publishEvent(any());
    }

    @Test
    void replaceEmitsEventWithOnlyFromOrOnlyUntil() {
        OffsetDateTime from = OffsetDateTime.parse("2026-11-08T10:00:00Z");
        RestrictionConfigurationCommand commandOnlyFrom = new RestrictionConfigurationCommand(
                RestrictionOperator.ALL,
                RestrictionOnUnmet.LOCKED,
                List.of(new RestrictionConditionCommand(RestrictionConditionType.DATE, from, null, null)));

        when(restrictionSetRepository.findByCourseSectionIdAndActiveTrue(sectionId))
                .thenReturn(Optional.empty());
        when(restrictionSetRepository.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
        when(restrictionSetRepository.save(any())).thenAnswer(call -> call.getArgument(0));

        service.replace(sectionId, commandOnlyFrom);

        ArgumentCaptor<CourseSectionAvailabilityChanged> captor =
                ArgumentCaptor.forClass(CourseSectionAvailabilityChanged.class);
        verify(eventPublisher).publishEvent(captor.capture());
        assertEquals(from.toInstant(), captor.getValue().availableFrom());
        org.junit.jupiter.api.Assertions.assertNull(captor.getValue().availableUntil());
    }

    @Test
    void getAllForCohortWithServiceScopeReturnsSets() {
        when(currentUserProvider.hasAuthority("course.sections.read")).thenReturn(false);
        when(currentUserProvider.hasAuthority("course.restrictions.read")).thenReturn(true);
        List<ContentRestrictionSet> expected = List.of(new ContentRestrictionSet(section, actor));
        when(restrictionSetRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(expected);

        List<ContentRestrictionSet> result = service.getAllForCohort(cohortId);

        assertEquals(expected, result);
        verify(accessPolicy).requireActiveCohort(cohortId);
    }

    @Test
    void getAllForCohortAsTeacherViewerReturnsSets() {
        when(currentUserProvider.hasAuthority("course.sections.read")).thenReturn(false);
        when(currentUserProvider.hasAuthority("course.restrictions.read")).thenReturn(false);
        when(currentUserProvider.getUserId()).thenReturn(actor);
        when(accessPolicy.isTeacherViewer(cohortId, actor)).thenReturn(true);
        List<ContentRestrictionSet> expected = List.of(new ContentRestrictionSet(section, actor));
        when(restrictionSetRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(expected);

        List<ContentRestrictionSet> result = service.getAllForCohort(cohortId);

        assertEquals(expected, result);
        verify(accessPolicy).requireActiveCohort(cohortId);
    }

    @Test
    void getAllForCohortAsUnauthorizedThrowsForbidden() {
        when(currentUserProvider.hasAuthority("course.sections.read")).thenReturn(false);
        when(currentUserProvider.hasAuthority("course.restrictions.read")).thenReturn(false);
        when(currentUserProvider.getUserId()).thenReturn(actor);
        when(accessPolicy.isTeacherViewer(cohortId, actor)).thenReturn(false);

        ResponseStatusException ex = assertThrows(
                ResponseStatusException.class,
                () -> service.getAllForCohort(cohortId));

        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
        verify(accessPolicy).requireActiveCohort(cohortId);
        verify(restrictionSetRepository, never()).findByCourseCohortIdAndActiveTrue(any());
    }
}
