package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.dtos.CloneCourseCohortRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortProfessorAssignmentDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortProfessorRoleDto;
import ar.edu.utn.frc.tup.p4.entities.ActivityType;
import ar.edu.utn.frc.tup.p4.entities.CohortMembership;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.ContentRestrictionSet;
import ar.edu.utn.frc.tup.p4.entities.CourseActivity;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.entities.CohortMembershipRole;
import ar.edu.utn.frc.tup.p4.repositories.ContentRestrictionSetRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseActivityRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseSectionRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseContentRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.content.CourseMaterialEvents;
import ar.edu.utn.frc.tup.p4.services.content.InteractiveHtmlPermission;
import ar.edu.utn.frc.tup.p4.services.storage.ObjectStorageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.springframework.context.ApplicationEventPublisher;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CourseCohortCloningServiceTest {

    @Mock
    private CourseCohortRepository courseCohortRepository;
    @Mock
    private CourseCohortProfessorRepository professorRepository;
    @Mock
    private CourseSectionRepository sectionRepository;
    @Mock
    private CourseActivityRepository activityRepository;
    @Mock
    private ContentRestrictionSetRepository restrictionSetRepository;
    @Mock
    private CourseContentRepository contentRepository;
    @Mock
    private ObjectStorageService objectStorageService;
    @Mock
    private CourseMaterialEvents materialEvents;
    @Mock
    private CurrentUserProvider currentUserProvider;
    @Mock
    private CohortMembershipResolver membershipResolver;
    @Mock
    private ApplicationEventPublisher applicationEvents;
    @Mock
    private InteractiveHtmlPermission interactiveHtmlPermission;

    private CourseCohortCloningService cloningService;

    private CourseBase courseBase;
    private CourseCohort originCohort;
    private UUID originCohortId;
    private UUID userId;

    @BeforeEach
    void setUp() {
        userId = UUID.randomUUID();
        originCohortId = UUID.randomUUID();
        Institution institution = new Institution("UTN", true);
        courseBase = TestOrganization.courseBase(institution, "Java Course", "Short", "Long", userId);
        originCohort = new CourseCohort(courseBase, LocalDate.now(), LocalDate.now().plusMonths(3));
        originCohort.setSettings(Map.of("color", "#FF5733", "modality", "PRESENCIAL"));
        CourseCohortContentCloner cloner = new CourseCohortContentCloner(sectionRepository,
                activityRepository, restrictionSetRepository, contentRepository,
                objectStorageService, materialEvents, interactiveHtmlPermission);
        CourseCohortProfessorAssigner professorAssigner = new CourseCohortProfessorAssigner(currentUserProvider);
        cloningService = new CourseCohortCloningService(courseCohortRepository, professorRepository, cloner,
                currentUserProvider, membershipResolver, applicationEvents, professorAssigner,
                java.time.Clock.systemDefaultZone());
    }

    @Test
    void cloneCohortFailsWhenDatesInvalid() {
        CloneCourseCohortRequestDto request = new CloneCourseCohortRequestDto()
                .name("Comisión 2K1 2026")
                .startDate(LocalDate.now().minusDays(1))
                .endDate(LocalDate.now().plusMonths(1));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> cloningService.cloneCohort(originCohortId, request));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
    }

    @Test
    void cloneCohortFailsWhenOriginNotFound() {
        CloneCourseCohortRequestDto request = new CloneCourseCohortRequestDto()
                .name("Comisión 2K1 2026")
                .startDate(LocalDate.now().plusDays(1))
                .endDate(LocalDate.now().plusMonths(1));

        when(courseCohortRepository.findByIdAndActiveTrue(originCohortId)).thenReturn(Optional.empty());

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> cloningService.cloneCohort(originCohortId, request));
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
    }

    @Test
    void cloneCohortFailsWhenUserLacksWritePermission() {
        CloneCourseCohortRequestDto request = new CloneCourseCohortRequestDto()
                .name("Comisión 2K1 2026")
                .startDate(LocalDate.now().plusDays(1))
                .endDate(LocalDate.now().plusMonths(1));

        when(courseCohortRepository.findByIdAndActiveTrue(originCohortId)).thenReturn(Optional.of(originCohort));
        when(currentUserProvider.hasRole("GESTOR")).thenReturn(false);
        CohortMembership readOnlyMembership = new CohortMembership(originCohortId, CohortMembershipRole.PROFESSOR_READ_ONLY, true, false);
        when(membershipResolver.getMembership(originCohortId)).thenReturn(readOnlyMembership);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> cloningService.cloneCohort(originCohortId, request));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
    }

    @Test
    void cloneCohortNeverCopiesAuthoringFromATrueOrigin() {
        originCohort.setAuthoringEnabled(true);
        CloneCourseCohortRequestDto request = new CloneCourseCohortRequestDto()
                .name("Comisión clonada")
                .startDate(LocalDate.now().plusDays(1))
                .endDate(LocalDate.now().plusMonths(2))
                .inheritProfessors(false)
                .inheritSections(false)
                .inheritRestrictions(false);

        when(courseCohortRepository.findByIdAndActiveTrue(originCohortId)).thenReturn(Optional.of(originCohort));
        when(currentUserProvider.hasRole("GESTOR")).thenReturn(true);
        when(currentUserProvider.getUserId()).thenReturn(userId);
        when(courseCohortRepository.save(any(CourseCohort.class))).thenAnswer(inv -> inv.getArgument(0));

        CourseCohort cloned = cloningService.cloneCohort(originCohortId, request);

        assertFalse(cloned.isAuthoringEnabled());
    }

    @Test
    void cloneCohortSuccessWithAllInheritedComponents() {
        originCohort.setSettings(Map.of(
                "color", "#FF5733",
                "modality", "PRESENCIAL",
                "tags", List.of("tag1", "tag2"),
                "visibility", "PUBLIC"
        ));

        CloneCourseCohortRequestDto request = new CloneCourseCohortRequestDto()
                .startDate(LocalDate.now().plusDays(1))
                .endDate(LocalDate.now().plusMonths(2))
                .name("Comisión 2K1 2026")
                .inheritSettings(true)
                .inheritTags(true)
                .inheritVisibility(true)
                .inheritProfessors(true)
                .inheritSections(true)
                .inheritRestrictions(true);

        when(courseCohortRepository.findByIdAndActiveTrue(originCohortId)).thenReturn(Optional.of(originCohort));
        when(currentUserProvider.hasRole("GESTOR")).thenReturn(true);
        when(currentUserProvider.getUserId()).thenReturn(userId);
        when(courseCohortRepository.save(any(CourseCohort.class))).thenAnswer(inv -> inv.getArgument(0));

        UUID profId = UUID.randomUUID();
        CourseCohortProfessor prof = CourseCohortProfessor.builder()
                .courseCohort(originCohort)
                .professorId(profId)
                .role(CohortProfessorRole.PROFESSOR)
                .active(true)
                .build();
        when(professorRepository.findByCourseCohortIdAndActiveTrue(originCohort.getId())).thenReturn(List.of(prof));

        CourseSection section = new CourseSection(originCohort, "Unidad 1", "Intro", 0);
        section.setId(UUID.randomUUID());
        when(sectionRepository.findByCourseCohortIdAndActiveTrueOrderByOrderIndexAsc(originCohort.getId()))
                .thenReturn(List.of(section));
        when(sectionRepository.save(any(CourseSection.class))).thenAnswer(inv -> inv.getArgument(0));

        CourseActivity act = new CourseActivity();
        act.setTitle("Guía de ejercicios");
        act.setActivityType(ActivityType.FILE);
        act.setOrderIndex(0);
        when(activityRepository.findByCourseSectionIdAndActiveTrueOrderByOrderIndexAsc(any())).thenReturn(List.of(act));
        when(activityRepository.save(any(CourseActivity.class))).thenAnswer(inv -> inv.getArgument(0));

        when(restrictionSetRepository.findByCourseSectionIdAndActiveTrue(any())).thenReturn(Optional.empty());
        when(contentRepository.findByCourseSectionIdInOrderByCreatedDatetimeAsc(any()))
                .thenReturn(List.of());

        CourseCohort result = cloningService.cloneCohort(originCohortId, request);

        assertNotNull(result);
        assertEquals(CohortStatus.DRAFT, result.getStatus());
        assertEquals(originCohort, result.getOrigin());
        assertEquals("Comisión 2K1 2026", result.getSettings().get("displayName"));
        assertEquals("#FF5733", result.getSettings().get("color"));
        assertEquals(List.of("tag1", "tag2"), result.getSettings().get("tags"));
        assertEquals("PUBLIC", result.getSettings().get("visibility"));
        assertTrue(result.getProfessors().stream().anyMatch(p -> p.getProfessorId().equals(profId)));

        verify(courseCohortRepository).save(any(CourseCohort.class));
        verify(sectionRepository).save(any(CourseSection.class));
        verify(activityRepository).save(any(CourseActivity.class));
    }

    @Test
    void cloneCohortSuccessWithCustomInheritedSettings() {
        originCohort.setSettings(Map.of(
                "color", "#FF5733",
                "modality", "PRESENCIAL",
                "tags", List.of("tag1", "tag2"),
                "visibility", "PUBLIC"
        ));

        CloneCourseCohortRequestDto request = new CloneCourseCohortRequestDto()
                .startDate(LocalDate.now().plusDays(1))
                .endDate(LocalDate.now().plusMonths(2))
                .name("Comisión 2K1 2026")
                .inheritSettings(false)
                .inheritTags(true)
                .inheritVisibility(false)
                .inheritColor(false)
                .inheritModality(false)
                .inheritProfessors(false)
                .inheritSections(false)
                .inheritRestrictions(false);

        when(courseCohortRepository.findByIdAndActiveTrue(originCohortId)).thenReturn(Optional.of(originCohort));
        when(currentUserProvider.hasRole("GESTOR")).thenReturn(true);
        when(currentUserProvider.getUserId()).thenReturn(userId);
        when(courseCohortRepository.save(any(CourseCohort.class))).thenAnswer(inv -> inv.getArgument(0));

        CourseCohort result = cloningService.cloneCohort(originCohortId, request);

        assertNotNull(result);
        assertEquals(CohortStatus.DRAFT, result.getStatus());
        assertEquals(originCohort, result.getOrigin());
        assertEquals("Comisión 2K1 2026", result.getSettings().get("displayName"));
        assertEquals(List.of("tag1", "tag2"), result.getSettings().get("tags"));
        org.junit.jupiter.api.Assertions.assertNull(result.getSettings().get("color"));
        org.junit.jupiter.api.Assertions.assertNull(result.getSettings().get("visibility"));
    }

    @Test
    void cloneCohortAppliesInheritFlagsToSettingsWrittenWithSnakeCaseKeys() {
        originCohort.setSettings(Map.of("max_students", 30, "enrollment_deadline", "2026-04-15",
                "start_time", "18:00"));

        CloneCourseCohortRequestDto request = new CloneCourseCohortRequestDto()
                .startDate(LocalDate.now().plusDays(1))
                .endDate(LocalDate.now().plusMonths(2))
                .inheritSettings(true)
                .inheritCapacity(false)
                .name("Comisión 3")
                .inheritProfessors(false)
                .inheritSections(false)
                .inheritRestrictions(false)
                .settings(Map.of("display_name", "Comisión 3"));

        when(courseCohortRepository.findByIdAndActiveTrue(originCohortId)).thenReturn(Optional.of(originCohort));
        when(currentUserProvider.hasRole("GESTOR")).thenReturn(true);
        when(currentUserProvider.getUserId()).thenReturn(userId);
        when(courseCohortRepository.save(any(CourseCohort.class))).thenAnswer(inv -> inv.getArgument(0));

        Map<String, Object> settings = cloningService.cloneCohort(originCohortId, request).getSettings();

        assertEquals(Map.of("startTime", "18:00", "name", "Comisión 3", "displayName", "Comisión 3"), settings);
    }

    private Map<String, Object> cloneSettingsWithSchedule(Map<String, Object> originSettings,
                                                          boolean inheritSettings,
                                                          boolean inheritSchedule) {
        originCohort.setSettings(originSettings);
        CloneCourseCohortRequestDto request = new CloneCourseCohortRequestDto()
                .startDate(LocalDate.now().plusDays(1))
                .endDate(LocalDate.now().plusMonths(2))
                .name("Comisión 4")
                .inheritSettings(inheritSettings)
                .inheritSchedule(inheritSchedule)
                .inheritProfessors(false)
                .inheritSections(false)
                .inheritRestrictions(false);

        when(courseCohortRepository.findByIdAndActiveTrue(originCohortId)).thenReturn(Optional.of(originCohort));
        when(currentUserProvider.hasRole("GESTOR")).thenReturn(true);
        when(currentUserProvider.getUserId()).thenReturn(userId);
        when(courseCohortRepository.save(any(CourseCohort.class))).thenAnswer(inv -> inv.getArgument(0));

        return cloningService.cloneCohort(originCohortId, request).getSettings();
    }

    @Test
    void cloneCohortInheritsClassDaysWithTheScheduleGroup() {
        Map<String, Object> settings = cloneSettingsWithSchedule(Map.of(
                "startTime", "08:00", "endTime", "14:00", "classroom", "Aula 5",
                "classDays", List.of("MONDAY", "WEDNESDAY")), false, true);

        assertEquals(List.of("MONDAY", "WEDNESDAY"), settings.get("classDays"));
        assertEquals("08:00", settings.get("startTime"));
        assertEquals("14:00", settings.get("endTime"));
        assertEquals("Aula 5", settings.get("classroom"));
    }

    @Test
    void cloneCohortDropsClassDaysWhenScheduleIsNotInheritedButSettingsAre() {
        Map<String, Object> settings = cloneSettingsWithSchedule(Map.of(
                "startTime", "08:00", "endTime", "14:00", "classroom", "Aula 5",
                "classDays", List.of("MONDAY", "WEDNESDAY"), "color", "#112233"), true, false);

        org.junit.jupiter.api.Assertions.assertFalse(settings.containsKey("classDays"));
        org.junit.jupiter.api.Assertions.assertFalse(settings.containsKey("startTime"));
        assertEquals("#112233", settings.get("color"));
    }

    @Test
    void cloneCohortWithoutOriginClassDaysClonesTheScheduleWithoutError() {
        Map<String, Object> settings = cloneSettingsWithSchedule(
                Map.of("startTime", "08:00", "endTime", "14:00"), false, true);

        assertEquals("08:00", settings.get("startTime"));
        org.junit.jupiter.api.Assertions.assertFalse(settings.containsKey("classDays"));
    }

    @Test
    void cloneCohortInheritsTheShortAndLongDescriptionsWithTheDescriptionGroup() {
        originCohort.setSettings(Map.of(
                "description", "Inglés inicial",
                "shortDescription", "Inglés inicial",
                "longDescription", "Lectura y escritura de textos técnicos"));

        CloneCourseCohortRequestDto request = new CloneCourseCohortRequestDto()
                .startDate(LocalDate.now().plusDays(1))
                .endDate(LocalDate.now().plusMonths(2))
                .name("INGLES-2027")
                .inheritSettings(false)
                .inheritDescription(true)
                .inheritProfessors(false)
                .inheritSections(false)
                .inheritRestrictions(false);

        when(courseCohortRepository.findByIdAndActiveTrue(originCohortId)).thenReturn(Optional.of(originCohort));
        when(currentUserProvider.hasRole("GESTOR")).thenReturn(true);
        when(currentUserProvider.getUserId()).thenReturn(userId);
        when(courseCohortRepository.save(any(CourseCohort.class))).thenAnswer(inv -> inv.getArgument(0));

        Map<String, Object> settings = cloningService.cloneCohort(originCohortId, request).getSettings();

        assertEquals("Inglés inicial", settings.get("shortDescription"));
        assertEquals("Lectura y escritura de textos técnicos", settings.get("longDescription"));
    }

    @Test
    void validateCloneRequestChecksAllInvalidScenarios() {
        // Null request
        ResponseStatusException ex1 = assertThrows(ResponseStatusException.class,
                () -> cloningService.cloneCohort(originCohortId, null));
        assertEquals(HttpStatus.BAD_REQUEST, ex1.getStatusCode());

        // Null start date
        CloneCourseCohortRequestDto noStart = new CloneCourseCohortRequestDto()
                .name("Valid Name").endDate(LocalDate.now().plusMonths(1));
        ResponseStatusException ex2 = assertThrows(ResponseStatusException.class,
                () -> cloningService.cloneCohort(originCohortId, noStart));
        assertEquals(HttpStatus.BAD_REQUEST, ex2.getStatusCode());

        // Null end date
        CloneCourseCohortRequestDto noEnd = new CloneCourseCohortRequestDto()
                .name("Valid Name").startDate(LocalDate.now().plusDays(1));
        ResponseStatusException ex3 = assertThrows(ResponseStatusException.class,
                () -> cloningService.cloneCohort(originCohortId, noEnd));
        assertEquals(HttpStatus.BAD_REQUEST, ex3.getStatusCode());

        // Blank name
        CloneCourseCohortRequestDto blankName = new CloneCourseCohortRequestDto()
                .name("   ").startDate(LocalDate.now().plusDays(1)).endDate(LocalDate.now().plusMonths(1));
        ResponseStatusException ex4 = assertThrows(ResponseStatusException.class,
                () -> cloningService.cloneCohort(originCohortId, blankName));
        assertEquals(HttpStatus.BAD_REQUEST, ex4.getStatusCode());

        // Start date equal to or after end date
        CloneCourseCohortRequestDto invalidRange = new CloneCourseCohortRequestDto()
                .name("Valid Name").startDate(LocalDate.now().plusMonths(1)).endDate(LocalDate.now().plusMonths(1));
        ResponseStatusException ex5 = assertThrows(ResponseStatusException.class,
                () -> cloningService.cloneCohort(originCohortId, invalidRange));
        assertEquals(HttpStatus.BAD_REQUEST, ex5.getStatusCode());
    }

    @Test
    void verifyClonePermissionThrowsForbiddenWhenUserCannotWrite() {
        CloneCourseCohortRequestDto request = new CloneCourseCohortRequestDto()
                .name("Cloned Cohort")
                .startDate(LocalDate.now().plusDays(1))
                .endDate(LocalDate.now().plusMonths(2));

        when(courseCohortRepository.findByIdAndActiveTrue(originCohortId)).thenReturn(Optional.of(originCohort));
        when(currentUserProvider.hasRole("GESTOR")).thenReturn(false);

        CohortMembership readOnlyMembership = new CohortMembership(
                originCohortId, CohortMembershipRole.PROFESSOR_READ_ONLY, true, false);
        when(membershipResolver.getMembership(originCohortId)).thenReturn(readOnlyMembership);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> cloningService.cloneCohort(originCohortId, request));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
    }

    @Test
    void cloneCohortAssignsExplicitProfessorsAndHandlesUnauthenticatedActor() {
        UUID profId1 = UUID.randomUUID();
        UUID profId2 = UUID.randomUUID();

        List<CohortProfessorAssignmentDto> assignments = List.of(
                new CohortProfessorAssignmentDto().professorId(profId1).role(CohortProfessorRoleDto.GESTOR),
                new CohortProfessorAssignmentDto().professorId(profId2), // null role defaults to PROFESSOR
                new CohortProfessorAssignmentDto().professorId(null) // null professorId skipped
        );

        CloneCourseCohortRequestDto request = new CloneCourseCohortRequestDto()
                .name("Cohort Explicit Profs")
                .startDate(LocalDate.now().plusDays(1))
                .endDate(LocalDate.now().plusMonths(2))
                .professors(assignments)
                .inheritSections(false)
                .inheritRestrictions(false);

        when(courseCohortRepository.findByIdAndActiveTrue(originCohortId)).thenReturn(Optional.of(originCohort));
        when(currentUserProvider.hasRole("GESTOR")).thenReturn(true);
        // resolveActingUserId throws ResponseStatusException -> catches and returns null
        when(currentUserProvider.getUserId()).thenThrow(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Unauthenticated"));
        when(courseCohortRepository.save(any(CourseCohort.class))).thenAnswer(inv -> inv.getArgument(0));

        CourseCohort cloned = cloningService.cloneCohort(originCohortId, request);
        assertNotNull(cloned);
        assertEquals(2, cloned.getProfessors().size());
    }

    @Test
    void cloneCohortAssignsActingUserAsProfessorWhenInheritProfessorsFalse() {
        CloneCourseCohortRequestDto request = new CloneCourseCohortRequestDto()
                .name("Cohort Without Inherited Professors")
                .startDate(LocalDate.now().plusDays(1))
                .endDate(LocalDate.now().plusMonths(2))
                .inheritProfessors(false)
                .inheritSections(false)
                .inheritRestrictions(false);

        when(courseCohortRepository.findByIdAndActiveTrue(originCohortId)).thenReturn(Optional.of(originCohort));
        when(currentUserProvider.hasRole("GESTOR")).thenReturn(false);
        CohortMembership membership = new CohortMembership(originCohortId, CohortMembershipRole.PROFESSOR, true, true);
        when(membershipResolver.getMembership(originCohortId)).thenReturn(membership);
        when(currentUserProvider.getUserId()).thenReturn(userId);
        when(courseCohortRepository.save(any(CourseCohort.class))).thenAnswer(inv -> inv.getArgument(0));

        CourseCohort cloned = cloningService.cloneCohort(originCohortId, request);

        assertNotNull(cloned);
        assertNotNull(cloned.getProfessors());
        assertEquals(1, cloned.getProfessors().size());
        CourseCohortProfessor assignment = cloned.getProfessors().get(0);
        assertEquals(userId, assignment.getProfessorId());
        assertEquals(CohortProfessorRole.PROFESSOR, assignment.getRole());
    }

    @Test
    void cloneCohortAssignsActingUserAsGestorWhenActorHasPlatformRole() {
        CloneCourseCohortRequestDto request = new CloneCourseCohortRequestDto()
                .name("Cohort Cloned By Gestor")
                .startDate(LocalDate.now().plusDays(1))
                .endDate(LocalDate.now().plusMonths(2))
                .inheritProfessors(false)
                .inheritSections(false)
                .inheritRestrictions(false);

        when(courseCohortRepository.findByIdAndActiveTrue(originCohortId)).thenReturn(Optional.of(originCohort));
        when(currentUserProvider.hasRole("GESTOR")).thenReturn(true);
        when(currentUserProvider.getUserId()).thenReturn(userId);
        when(courseCohortRepository.save(any(CourseCohort.class))).thenAnswer(inv -> inv.getArgument(0));

        CourseCohort cloned = cloningService.cloneCohort(originCohortId, request);

        assertNotNull(cloned);
        assertNotNull(cloned.getProfessors());
        assertEquals(1, cloned.getProfessors().size());
        CourseCohortProfessor assignment = cloned.getProfessors().get(0);
        assertEquals(userId, assignment.getProfessorId());
        assertEquals(CohortProfessorRole.GESTOR, assignment.getRole());
    }

    @Test
    void cloneCohortAssignsActingUserWhenNotPresentInOriginCohort() {
        UUID originProfId = UUID.randomUUID();
        CourseCohortProfessor originProf = CourseCohortProfessor.builder()
                .courseCohort(originCohort)
                .professorId(originProfId)
                .role(CohortProfessorRole.PROFESSOR)
                .active(true)
                .build();
        when(professorRepository.findByCourseCohortIdAndActiveTrue(originCohort.getId()))
                .thenReturn(List.of(originProf));

        CloneCourseCohortRequestDto request = new CloneCourseCohortRequestDto()
                .name("Cohort From Another Professor")
                .startDate(LocalDate.now().plusDays(1))
                .endDate(LocalDate.now().plusMonths(2))
                .inheritProfessors(true)
                .inheritSections(false)
                .inheritRestrictions(false);

        when(courseCohortRepository.findByIdAndActiveTrue(originCohortId)).thenReturn(Optional.of(originCohort));
        when(currentUserProvider.hasRole("GESTOR")).thenReturn(false);
        CohortMembership membership = new CohortMembership(originCohortId, CohortMembershipRole.PROFESSOR, true, true);
        when(membershipResolver.getMembership(originCohortId)).thenReturn(membership);
        when(currentUserProvider.getUserId()).thenReturn(userId);
        when(courseCohortRepository.save(any(CourseCohort.class))).thenAnswer(inv -> inv.getArgument(0));

        CourseCohort cloned = cloningService.cloneCohort(originCohortId, request);

        assertNotNull(cloned);
        assertNotNull(cloned.getProfessors());
        assertEquals(2, cloned.getProfessors().size());
        assertTrue(cloned.getProfessors().stream().anyMatch(p -> p.getProfessorId().equals(originProfId)
                && p.getRole() == CohortProfessorRole.PROFESSOR));
        assertTrue(cloned.getProfessors().stream().anyMatch(p -> p.getProfessorId().equals(userId)
                && p.getRole() == CohortProfessorRole.PROFESSOR));
    }

    @Test
    void cloneCohortDoesNotDuplicateActingUserWhenAlreadyInOriginCohort() {
        CourseCohortProfessor originProf = CourseCohortProfessor.builder()
                .courseCohort(originCohort)
                .professorId(userId)
                .role(CohortProfessorRole.PROFESSOR)
                .active(true)
                .build();
        when(professorRepository.findByCourseCohortIdAndActiveTrue(originCohort.getId()))
                .thenReturn(List.of(originProf));

        CloneCourseCohortRequestDto request = new CloneCourseCohortRequestDto()
                .name("Cohort Inheriting Same Professor")
                .startDate(LocalDate.now().plusDays(1))
                .endDate(LocalDate.now().plusMonths(2))
                .inheritProfessors(true)
                .inheritSections(false)
                .inheritRestrictions(false);

        when(courseCohortRepository.findByIdAndActiveTrue(originCohortId)).thenReturn(Optional.of(originCohort));
        when(currentUserProvider.hasRole("GESTOR")).thenReturn(false);
        CohortMembership membership = new CohortMembership(originCohortId, CohortMembershipRole.PROFESSOR, true, true);
        when(membershipResolver.getMembership(originCohortId)).thenReturn(membership);
        when(currentUserProvider.getUserId()).thenReturn(userId);
        when(courseCohortRepository.save(any(CourseCohort.class))).thenAnswer(inv -> inv.getArgument(0));

        CourseCohort cloned = cloningService.cloneCohort(originCohortId, request);

        assertNotNull(cloned);
        assertNotNull(cloned.getProfessors());
        assertEquals(1, cloned.getProfessors().size());
        assertEquals(userId, cloned.getProfessors().get(0).getProfessorId());
    }
}
