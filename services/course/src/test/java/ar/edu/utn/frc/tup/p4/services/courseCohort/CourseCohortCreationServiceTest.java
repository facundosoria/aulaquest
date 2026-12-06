package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.dtos.CloneCourseCohortRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortProfessorAssignmentDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateCourseCohortRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.ProfessorAssigned;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CourseCohortCreationServiceTest {

    @Mock
    private CourseCohortRepository courseCohortRepository;

    @Mock
    private CourseBaseRepository courseBaseRepository;

    @Mock
    private CurrentUserProvider currentUserProvider;

    @Mock
    private CourseCohortProfessorAssigner professorAssigner;

    @Mock
    private CourseCohortCloningService cohortCloningService;

    @Mock
    private CourseGitConfigService gitConfigService;

    @Mock
    private CalibrationDueNotifier calibrationDueNotifier;

    @Mock
    private ApplicationEventPublisher applicationEventPublisher;

    private CourseCohortCreationService creationService;

    private final UUID baseId = UUID.randomUUID();
    private final UUID actorId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        creationService = new CourseCohortCreationService(
                courseCohortRepository, courseBaseRepository, currentUserProvider,
                professorAssigner, cohortCloningService, gitConfigService,
                calibrationDueNotifier, applicationEventPublisher, java.time.Clock.systemDefaultZone());
    }

    @Test
    void cloneCohortDelegatesToCloningServiceAndNotifiesCalibration() {
        UUID originId = UUID.randomUUID();
        CloneCourseCohortRequestDto cloneReq = new CloneCourseCohortRequestDto();
        CourseCohort cloned = new CourseCohort();
        cloned.setId(UUID.randomUUID());

        when(cohortCloningService.cloneCohort(originId, cloneReq)).thenReturn(cloned);

        CourseCohort result = creationService.cloneCohort(originId, cloneReq);

        assertThat(result).isSameAs(cloned);
        verify(calibrationDueNotifier).notifyIfDue(cloned);
    }

    @Test
    void createCohortValidatesMandatoryFields() {
        assertThrowsBadRequest(() -> creationService.createCohort(null));

        CreateCourseCohortRequestDto req = new CreateCourseCohortRequestDto();
        assertThrowsBadRequest(() -> creationService.createCohort(req));

        req.setCourseBaseId(baseId);
        assertThrowsBadRequest(() -> creationService.createCohort(req));

        req.setStartDate(LocalDate.now().plusDays(1));
        assertThrowsBadRequest(() -> creationService.createCohort(req));

        req.setEndDate(LocalDate.now().plusDays(2));
        // Professor check fails when none provided and not acting professor

        assertThrowsBadRequest(() -> creationService.createCohort(req));
    }

    @Test
    void createCohortValidatesDateRules() {
        CreateCourseCohortRequestDto req = validRequest();
        req.setStartDate(LocalDate.now().minusDays(1));
        assertThrowsBadRequest(() -> creationService.createCohort(req));

        req.setStartDate(LocalDate.now().plusDays(5));
        req.setEndDate(LocalDate.now().plusDays(2));
        assertThrowsBadRequest(() -> creationService.createCohort(req));
    }

    @Test
    void createCohortThrowsNotFoundWhenCourseBaseInactiveOrMissing() {
        CreateCourseCohortRequestDto req = validRequest();
        when(courseBaseRepository.findByIdAndActiveTrue(baseId)).thenReturn(Optional.empty());

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> creationService.createCohort(req));
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
    }

    @Test
    void createCohortValidatesEnrollmentSettingsDates() {
        CreateCourseCohortRequestDto req = validRequest();
        CourseBase base = mockCourseBase(baseId);
        when(courseBaseRepository.findByIdAndActiveTrue(baseId)).thenReturn(Optional.of(base));

        // Case 1: deadline before start
        req.setSettings(Map.of(
                "enrollmentStartDate", LocalDate.now().plusDays(10).toString(),
                "enrollmentDeadline", LocalDate.now().plusDays(5).toString()));

        assertThrowsBadRequest(() -> creationService.createCohort(req));

        // Case 2: deadline after cohort end
        req.setSettings(Map.of(
                "enrollmentDeadline", LocalDate.now().plusDays(60).toString()));
        assertThrowsBadRequest(() -> creationService.createCohort(req));
    }

    @Test
    void createCohortSuccessfullyCreatesCohortWithProfessorsAndGitIntegration() {
        CreateCourseCohortRequestDto req = validRequest();
        req.setAiEnabled(true);
        req.setOrganization("my-org");
        req.setSettings(Map.of(
                "displayName", "Comision 1",
                "enrollmentStartDate", LocalDate.now().plusDays(2).toString(),
                "enrollmentDeadline", LocalDate.now().plusDays(10).toString()));

        CourseBase base = mockCourseBase(baseId);
        when(courseBaseRepository.findByIdAndActiveTrue(baseId)).thenReturn(Optional.of(base));
        when(currentUserProvider.getUserId()).thenReturn(actorId);

        UUID profId = UUID.randomUUID();
        CourseCohort savedCohort = new CourseCohort(base, req.getStartDate(), req.getEndDate());
        savedCohort.setId(UUID.randomUUID());

        CourseCohortProfessor assignment = CourseCohortProfessor.builder()
                .professorId(profId)
                .role(CohortProfessorRole.PROFESSOR)
                .courseCohort(savedCohort)
                .build();
        savedCohort.setProfessors(new ArrayList<>(List.of(assignment)));

        when(courseCohortRepository.save(any(CourseCohort.class))).thenReturn(savedCohort);

        CourseCohort result = creationService.createCohort(req);

        assertThat(result).isSameAs(savedCohort);
        verify(professorAssigner).assignProfessors(any(CourseCohort.class), eq(req), eq(actorId));
        verify(gitConfigService).setGitIntegrationOnCreation(savedCohort, "my-org", actorId);
        verify(calibrationDueNotifier).notifyIfDue(savedCohort);

        ArgumentCaptor<CourseCohort> cohortCaptor = ArgumentCaptor.forClass(CourseCohort.class);
        verify(courseCohortRepository).save(cohortCaptor.capture());
        org.junit.jupiter.api.Assertions.assertFalse(cohortCaptor.getValue().isAiEnabled());
        org.junit.jupiter.api.Assertions.assertNotNull(cohortCaptor.getValue().getAiRequestedAt());
        ArgumentCaptor<ProfessorAssigned> captor = ArgumentCaptor.forClass(ProfessorAssigned.class);
        verify(applicationEventPublisher).publishEvent(captor.capture());
        assertThat(captor.getValue().professorId()).isEqualTo(profId);
        assertThat(captor.getValue().role()).isEqualTo("PROFESSOR");
        assertThat(captor.getValue().assignedByUserId()).isEqualTo(actorId);
    }

    @Test
    void createCohortStartsWithAuthoringDisabled() {
        CreateCourseCohortRequestDto req = validRequest();
        CourseBase base = mockCourseBase(baseId);
        when(courseBaseRepository.findByIdAndActiveTrue(baseId)).thenReturn(Optional.of(base));
        when(currentUserProvider.getUserId()).thenReturn(actorId);
        when(courseCohortRepository.save(any(CourseCohort.class))).thenAnswer(inv -> inv.getArgument(0));

        creationService.createCohort(req);

        ArgumentCaptor<CourseCohort> captor = ArgumentCaptor.forClass(CourseCohort.class);
        verify(courseCohortRepository).save(captor.capture());
        assertFalse(captor.getValue().isAuthoringEnabled());
    }

    @Test
    void createCohortFallsBackToActingCreatorWhenNoProfessorsExplicitlyGiven() {
        CreateCourseCohortRequestDto req = new CreateCourseCohortRequestDto();
        req.setCourseBaseId(baseId);
        req.setStartDate(LocalDate.now().plusDays(1));
        req.setEndDate(LocalDate.now().plusDays(30));


        when(currentUserProvider.getUserId()).thenReturn(actorId);

        CourseBase base = mockCourseBase(baseId);
        when(courseBaseRepository.findByIdAndActiveTrue(baseId)).thenReturn(Optional.of(base));

        CourseCohort savedCohort = new CourseCohort(base, req.getStartDate(), req.getEndDate());
        savedCohort.setId(UUID.randomUUID());
        when(courseCohortRepository.save(any(CourseCohort.class))).thenReturn(savedCohort);

        CourseCohort result = creationService.createCohort(req);
        assertThat(result).isSameAs(savedCohort);
    }

    private CourseBase mockCourseBase(UUID id) {
        CourseBase base = org.mockito.Mockito.mock(CourseBase.class);
        org.mockito.Mockito.lenient().when(base.getId()).thenReturn(id);
        return base;
    }

    private CreateCourseCohortRequestDto validRequest() {
        CreateCourseCohortRequestDto req = new CreateCourseCohortRequestDto();
        req.setCourseBaseId(baseId);
        req.setStartDate(LocalDate.now().plusDays(1));
        req.setEndDate(LocalDate.now().plusDays(30));

        CohortProfessorAssignmentDto prof = new CohortProfessorAssignmentDto();
        prof.setProfessorId(UUID.randomUUID());
        req.setProfessors(List.of(prof));
        return req;
    }

    private void assertThrowsBadRequest(org.junit.jupiter.api.function.Executable executable) {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, executable);
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
    }

    @Test
    void constructorsAndResolveOrganizationVariations() {
        // Constructor 1
        CourseCohortCreationService service1 = new CourseCohortCreationService(
                courseCohortRepository, courseBaseRepository, currentUserProvider,
                professorAssigner, cohortCloningService, calibrationDueNotifier);
        org.junit.jupiter.api.Assertions.assertNotNull(service1);

        // Constructor 2
        CourseCohortCreationService service2 = new CourseCohortCreationService(
                courseCohortRepository, courseBaseRepository, currentUserProvider,
                professorAssigner, cohortCloningService, gitConfigService, calibrationDueNotifier);
        org.junit.jupiter.api.Assertions.assertNotNull(service2);

        CourseBase base = mockCourseBase(baseId);
        when(courseBaseRepository.findByIdAndActiveTrue(baseId)).thenReturn(Optional.of(base));
        when(currentUserProvider.getUserId()).thenReturn(actorId);

        // Test with organization field
        CreateCourseCohortRequestDto req1 = validRequest();
        req1.setOrganization("my-org");
        CourseCohort saved1 = new CourseCohort(base, req1.getStartDate(), req1.getEndDate());
        saved1.setId(UUID.randomUUID());
        when(courseCohortRepository.save(any())).thenReturn(saved1);

        creationService.createCohort(req1);
        verify(gitConfigService).setGitIntegrationOnCreation(eq(saved1), eq("my-org"), any());

        // Test with gitOrganization field
        CreateCourseCohortRequestDto req2 = validRequest();
        req2.setGitOrganization("git-org-field");
        creationService.createCohort(req2);
        verify(gitConfigService).setGitIntegrationOnCreation(eq(saved1), eq("git-org-field"), any());

        // Test with settings keys
        List<String> keys = List.of("gitOrganization", "git_organization", "githubOrganization", "github_organization", "organization");
        for (String k : keys) {
            CreateCourseCohortRequestDto reqKey = validRequest();
            reqKey.setSettings(Map.of(k, "org-from-" + k));
            creationService.createCohort(reqKey);
            verify(gitConfigService).setGitIntegrationOnCreation(eq(saved1), eq("org-from-" + k), any());
        }
    }
}
