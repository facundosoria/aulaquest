package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.dtos.CohortArchiveConflictCodeDto;
import ar.edu.utn.frc.tup.p4.entities.CohortMembership;
import ar.edu.utn.frc.tup.p4.entities.CohortMembershipRole;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.survey.CohortSurveyActivationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CourseCohortArchiveServiceTest {

    @Mock
    private CourseCohortRepository courseCohortRepository;

    @Mock
    private EnrollmentRepository enrollmentRepository;

    @Mock
    private CourseCohortService courseCohortService;

    @Mock
    private CohortArchiveRules archiveRules;

    @Mock
    private CurrentUserProvider currentUserProvider;

    @Mock
    private ApplicationEventPublisher applicationEvents;

    @Mock
    private CohortSurveyActivationService surveyActivationService;

    @Mock
    private CohortNoticeRecipients noticeRecipients;

    @Test
    void inconsistentFinalStatusCountsFailWithDetailsBeforePublishingEvent() {
        UUID cohortId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        CourseCohort cohort = CourseCohort.builder()
                .id(cohortId)
                .courseBase(mock(CourseBase.class))
                .professors(new ArrayList<>())
                .build();
        CourseCohortArchiveService service = new CourseCohortArchiveService(
                courseCohortRepository, enrollmentRepository, courseCohortService, archiveRules,
                currentUserProvider, applicationEvents, surveyActivationService, noticeRecipients);

        EnrollmentRepository.AcademicStatusCount statusCount = mock(EnrollmentRepository.AcademicStatusCount.class);
        when(courseCohortRepository.findByIdAndActiveTrueForUpdate(cohortId)).thenReturn(Optional.of(cohort));
        when(courseCohortService.getMembership(cohortId)).thenReturn(new CohortMembership(
                cohortId, CohortMembershipRole.GESTOR, true, true));
        when(courseCohortRepository.save(cohort)).thenReturn(cohort);
        when(currentUserProvider.getUserId()).thenReturn(actorId);
        when(courseCohortService.hasTeachingAssignment(cohortId, actorId)).thenReturn(true);
        when(enrollmentRepository.countFinalAcademicStatusByCohort(cohortId, EnrollmentStatus.VALIDATED))
                .thenReturn(List.of(statusCount));
        when(statusCount.getFinalAcademicStatus()).thenReturn("PROMOTED");
        when(statusCount.getCount()).thenReturn(2L);
        when(enrollmentRepository.countByCourseCohortIdAndStatusAndActiveTrue(cohortId, EnrollmentStatus.VALIDATED))
                .thenReturn(3L);

        CohortArchiveConflictException exception = assertThrows(CohortArchiveConflictException.class,
                () -> service.archive(cohortId));

        assertEquals(CohortArchiveConflictCodeDto.MISSING_FINAL_ACADEMIC_STATUS, exception.getConflictCode());
        verify(applicationEvents, never()).publishEvent(any());
    }

    @Test
    void unassignedAdminNeedsTheArchivePermissionEvenWhenMembershipHasGlobalWriteCapability() {
        UUID cohortId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        CourseCohort cohort = CourseCohort.builder().id(cohortId).build();
        CourseCohortArchiveService service = newService();
        when(courseCohortRepository.findByIdAndActiveTrueForUpdate(cohortId)).thenReturn(Optional.of(cohort));
        when(courseCohortService.getMembership(cohortId)).thenReturn(new CohortMembership(
                cohortId, CohortMembershipRole.PROFESSOR_READ_ONLY, true, true));
        when(currentUserProvider.getUserId()).thenReturn(actorId);
        when(courseCohortService.hasTeachingAssignment(cohortId, actorId)).thenReturn(false);
        when(courseCohortService.canArchiveAnyCohort()).thenReturn(false);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> service.archive(cohortId));

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
        verify(archiveRules, never()).assertCanArchive(cohort);
    }

    @Test
    void assignedReadOnlyProfessorCannotUseGlobalArchivePermission() {
        UUID cohortId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        CourseCohort cohort = CourseCohort.builder().id(cohortId).build();
        CourseCohortArchiveService service = newService();
        when(courseCohortRepository.findByIdAndActiveTrueForUpdate(cohortId)).thenReturn(Optional.of(cohort));
        when(courseCohortService.getMembership(cohortId)).thenReturn(new CohortMembership(
                cohortId, CohortMembershipRole.PROFESSOR_READ_ONLY, true, false));
        when(currentUserProvider.getUserId()).thenReturn(actorId);
        when(courseCohortService.hasTeachingAssignment(cohortId, actorId)).thenReturn(true);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> service.archive(cohortId));

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
        verify(archiveRules, never()).assertCanArchive(cohort);
        verify(courseCohortService, never()).canArchiveAnyCohort();
    }

    private CourseCohortArchiveService newService() {
        return new CourseCohortArchiveService(courseCohortRepository, enrollmentRepository, courseCohortService,
                archiveRules, currentUserProvider, applicationEvents, surveyActivationService, noticeRecipients);
    }
}
