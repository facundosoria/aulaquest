package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.clients.UsersProfileClient;
import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.dtos.CohortProfessorRoleDto;
import ar.edu.utn.frc.tup.p4.dtos.InviteProfessorRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.ProfessorAssigned;
import org.springframework.context.ApplicationEventPublisher;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CourseCohortProfessorServiceTest {

    @Mock
    private CourseCohortProfessorRepository courseCohortProfessorRepository;

    @Mock
    private CourseCohortRepository courseCohortRepository;

    @Mock
    private ApplicationEventPublisher applicationEventPublisher;

    @Mock
    private CurrentUserProvider currentUserProvider;

    @Mock
    private CalibrationDueNotifier calibrationDue;

    @Mock
    private UsersProfileClient usersProfileClient;

    @InjectMocks
    private CourseCohortProfessorService courseCohortProfessorService;

    @Test
    void invitesProfessorWithReadWriteRoleToAnActiveCohort() {
        UUID cohortId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();
        CourseCohort cohort = activeCohort(cohortId);
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(courseCohortProfessorRepository.existsByCourseCohortIdAndProfessorIdAndActiveTrue(cohortId, professorId))
                .thenReturn(false);
        when(usersProfileClient.fetchEmail(professorId.toString(), TestOrganization.ID))
                .thenReturn(Optional.of("usuario159@example.com"));
        when(courseCohortProfessorRepository.save(any(CourseCohortProfessor.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        InviteProfessorRequestDto request = new InviteProfessorRequestDto()
                .professorId(professorId)
                .rol(CohortProfessorRoleDto.PROFESSOR);

        CourseCohortProfessor assignment = courseCohortProfessorService.invite(cohortId, request);

        assertNotNull(assignment);
        assertEquals(cohort, assignment.getCourseCohort());
        assertEquals(professorId, assignment.getProfessorId());
        assertEquals(CohortProfessorRole.PROFESSOR, assignment.getRole());
        assertEquals("usuario159@example.com", assignment.getInstitutionalEmail());
        assertTrue(assignment.isActive());
        assertNotNull(assignment.getCreatedDatetime());
        assertNotNull(assignment.getLastUpdatedDatetime());
        verify(courseCohortProfessorRepository).save(assignment);
        verify(applicationEventPublisher).publishEvent(any(ProfessorAssigned.class));
        verify(calibrationDue).notifyIfDue(cohort);
    }

    @Test
    void invitesProfessorGracefullyWhenEmailLookupFailsOrIsEmpty() {
        UUID cohortId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();
        CourseCohort cohort = activeCohort(cohortId);
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(courseCohortProfessorRepository.existsByCourseCohortIdAndProfessorIdAndActiveTrue(cohortId, professorId))
                .thenReturn(false);
        when(usersProfileClient.fetchEmail(professorId.toString(), TestOrganization.ID))
                .thenThrow(new RuntimeException("Connection timeout"));
        when(courseCohortProfessorRepository.save(any(CourseCohortProfessor.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        InviteProfessorRequestDto request = new InviteProfessorRequestDto()
                .professorId(professorId)
                .rol(CohortProfessorRoleDto.PROFESSOR);

        CourseCohortProfessor assignment = courseCohortProfessorService.invite(cohortId, request);

        assertNotNull(assignment);
        assertEquals(professorId, assignment.getProfessorId());
        assertNull(assignment.getInstitutionalEmail());
        verify(courseCohortProfessorRepository).save(assignment);
    }

    @Test
    void invitesProfessorWithReadOnlyRoleToAnActiveCohort() {
        UUID cohortId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();
        CourseCohort cohort = activeCohort(cohortId);
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(courseCohortProfessorRepository.existsByCourseCohortIdAndProfessorIdAndActiveTrue(cohortId, professorId))
                .thenReturn(false);
        when(courseCohortProfessorRepository.save(any(CourseCohortProfessor.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        InviteProfessorRequestDto request = new InviteProfessorRequestDto()
                .professorId(professorId)
                .rol(CohortProfessorRoleDto.PROFESSOR_READ_ONLY);

        CourseCohortProfessor assignment = courseCohortProfessorService.invite(cohortId, request);

        assertEquals(CohortProfessorRole.PROFESSOR_READ_ONLY, assignment.getRole());
        verify(calibrationDue, never()).notifyIfDue(any());
    }

    @Test
    void invitesStudentAsTeachingStaffWithReadWriteRoleToAnActiveCohort() {
        UUID cohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        CourseCohort cohort = activeCohort(cohortId);
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(courseCohortProfessorRepository.existsByCourseCohortIdAndProfessorIdAndActiveTrue(cohortId, studentId))
                .thenReturn(false);
        when(courseCohortProfessorRepository.save(any(CourseCohortProfessor.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        InviteProfessorRequestDto request = new InviteProfessorRequestDto()
                .professorId(studentId)
                .rol(CohortProfessorRoleDto.PROFESSOR);

        CourseCohortProfessor assignment = courseCohortProfessorService.invite(cohortId, request);

        assertNotNull(assignment);
        assertEquals(studentId, assignment.getProfessorId());
        assertEquals(CohortProfessorRole.PROFESSOR, assignment.getRole());
        verify(courseCohortProfessorRepository).save(assignment);
    }

    @Test
    void rejectsInvitationWhenCohortDoesNotExistOrIsInactive() {
        UUID missingId = UUID.randomUUID();
        when(courseCohortRepository.findByIdAndActiveTrue(missingId)).thenReturn(Optional.empty());

        InviteProfessorRequestDto request = new InviteProfessorRequestDto()
                .professorId(UUID.randomUUID())
                .rol(CohortProfessorRoleDto.PROFESSOR);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> courseCohortProfessorService.invite(missingId, request));

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
        assertEquals("Course Cohort not found or inactive", exception.getReason());
        verifyNoInteractions(courseCohortProfessorRepository);
    }

    @Test
    void rejectsDuplicateInvitationWhenProfessorIsAlreadyAssigned() {
        UUID cohortId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId))
                .thenReturn(Optional.of(activeCohort(cohortId)));
        when(courseCohortProfessorRepository.existsByCourseCohortIdAndProfessorIdAndActiveTrue(cohortId, professorId))
                .thenReturn(true);

        InviteProfessorRequestDto request = new InviteProfessorRequestDto()
                .professorId(professorId)
                .rol(CohortProfessorRoleDto.PROFESSOR);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> courseCohortProfessorService.invite(cohortId, request));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        assertEquals("Professor is already assigned to this Course Cohort", exception.getReason());
        verify(courseCohortProfessorRepository, never()).save(any());
    }
    @Test
    void reactivatesWithdrawnProfessorWhenInvitedAgain() {
        UUID cohortId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();
        CourseCohort cohort = activeCohort(cohortId);
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId))
                .thenReturn(Optional.of(cohort));
        when(courseCohortProfessorRepository.existsByCourseCohortIdAndProfessorIdAndActiveTrue(cohortId, professorId))
                .thenReturn(false);

        CourseCohortProfessor inactiveAssignment = CourseCohortProfessor.builder()
                .courseCohort(cohort)
                .professorId(professorId)
                .role(CohortProfessorRole.PROFESSOR_READ_ONLY)
                .active(false)
                .build();
        when(courseCohortProfessorRepository.findFirstByCourseCohortIdAndProfessorId(cohortId, professorId))
                .thenReturn(Optional.of(inactiveAssignment));
        when(courseCohortProfessorRepository.save(any(CourseCohortProfessor.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        InviteProfessorRequestDto request = new InviteProfessorRequestDto()
                .professorId(professorId)
                .rol(CohortProfessorRoleDto.PROFESSOR);

        CourseCohortProfessor result = courseCohortProfessorService.invite(cohortId, request);

        assertNotNull(result);
        assertTrue(result.isActive());
        assertEquals(CohortProfessorRole.PROFESSOR, result.getRole());
        verify(courseCohortProfessorRepository).save(inactiveAssignment);
    }


    @Test
    void rejectsInvitationWhenMandatoryFieldsAreMissing() {
        UUID cohortId = UUID.randomUUID();

        assertThrows(ResponseStatusException.class, () -> courseCohortProfessorService.invite(
                cohortId, null));

        InviteProfessorRequestDto noProfessor = new InviteProfessorRequestDto()
                .rol(CohortProfessorRoleDto.PROFESSOR);
        assertThrows(ResponseStatusException.class, () -> courseCohortProfessorService.invite(
                cohortId, noProfessor));

        InviteProfessorRequestDto noRol = new InviteProfessorRequestDto()
                .professorId(UUID.randomUUID());
        assertThrows(ResponseStatusException.class, () -> courseCohortProfessorService.invite(
                cohortId, noRol));

        verifyNoInteractions(courseCohortRepository, courseCohortProfessorRepository);
    }

    @Test
    void listsAssignedProfessorsForAnActiveCohort() {
        UUID cohortId = UUID.randomUUID();
        CourseCohort cohort = activeCohort(cohortId);
        Pageable pageable = PageRequest.of(0, 20);
        CourseCohortProfessor assignment =
                new CourseCohortProfessor(cohort, UUID.randomUUID(), CohortProfessorRole.PROFESSOR);
        Page<CourseCohortProfessor> page =
                new PageImpl<>(List.of(assignment), pageable, 1);
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(courseCohortProfessorRepository.findByCourseCohortIdAndActiveTrue(cohortId, pageable))
                .thenReturn(page);

        Page<CourseCohortProfessor> result =
                courseCohortProfessorService.getAssignedProfessors(cohortId, pageable);

        assertEquals(page, result);
        verify(courseCohortProfessorRepository).findByCourseCohortIdAndActiveTrue(cohortId, pageable);
    }

    @Test
    void rejectsListingWhenCohortDoesNotExistOrIsInactive() {
        UUID missingId = UUID.randomUUID();
        when(courseCohortRepository.findByIdAndActiveTrue(missingId)).thenReturn(Optional.empty());

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> courseCohortProfessorService.getAssignedProfessors(
                        missingId, PageRequest.of(0, 20)));

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
        assertEquals("Course Cohort not found or inactive", exception.getReason());
        verifyNoInteractions(courseCohortProfessorRepository);
    }

    private CourseCohort activeCohort(UUID cohortId) {
        CourseCohort cohort = new CourseCohort(
                new CourseBase(null, null, "Test Course", null, null, null, TestOrganization.ID),
                LocalDate.of(2026, 4, 1), LocalDate.of(2026, 7, 31));
        cohort.setId(cohortId);
        return cohort;
    }
}