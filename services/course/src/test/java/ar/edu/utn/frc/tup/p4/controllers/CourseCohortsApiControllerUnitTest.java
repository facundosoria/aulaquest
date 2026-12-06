package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.AssignParticipantGroupRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortGroupDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortMembershipResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortParticipantDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseCohortProfessorPageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateCohortGroupRequestDto;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortGroupService;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortParticipantService;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CourseCohortListingResponseService;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CourseCohortProfessorResponseService;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CourseCohortResponseService;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CourseGitConfigService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CourseCohortsApiControllerUnitTest {

    @Mock
    private CourseCohortResponseService courseCohortService;
    @Mock
    private CourseCohortListingResponseService cohortListingService;
    @Mock
    private CourseCohortProfessorResponseService courseCohortProfessorService;
    @Mock
    private CohortParticipantService cohortParticipantService;
    @Mock
    private CohortGroupService cohortGroupService;
    @Mock
    private CourseGitConfigService courseGitConfigService;
    @Mock
    private CurrentUserProvider currentUserProvider;

    private CourseCohortsApiController controller;

    private final UUID cohortId = UUID.randomUUID();
    private final UUID groupId = UUID.randomUUID();
    private final UUID participantId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        controller = new CourseCohortsApiController(
                courseCohortService, cohortListingService, courseCohortProfessorService, currentUserProvider);
        controller.setCohortParticipantService(cohortParticipantService);
        controller.setCohortGroupService(cohortGroupService);
        controller.setCourseGitConfigService(courseGitConfigService);
    }

    @Test
    void createUpdateDeleteCohortGroup() {
        CreateCohortGroupRequestDto createReq = new CreateCohortGroupRequestDto().name("Group 1");
        CohortGroupDto groupDto = new CohortGroupDto().id(groupId).name("Group 1");
        when(cohortGroupService.create(cohortId, createReq)).thenReturn(groupDto);

        ResponseEntity<CohortGroupDto> created = controller.createCourseCohortGroup(cohortId, createReq);
        assertEquals(HttpStatus.CREATED, created.getStatusCode());
        assertEquals(groupDto, created.getBody());

        when(cohortGroupService.update(cohortId, groupId, createReq)).thenReturn(groupDto);
        ResponseEntity<CohortGroupDto> updated = controller.updateCourseCohortGroup(cohortId, groupId, createReq);
        assertEquals(HttpStatus.OK, updated.getStatusCode());
        assertEquals(groupDto, updated.getBody());

        ResponseEntity<Void> deleted = controller.deleteCourseCohortGroup(cohortId, groupId);
        assertEquals(HttpStatus.NO_CONTENT, deleted.getStatusCode());
        verify(cohortGroupService).delete(cohortId, groupId);
    }

    @Test
    void replaceAndRemoveParticipantGroup() {
        AssignParticipantGroupRequestDto assignReq = new AssignParticipantGroupRequestDto().cohortGroupId(groupId);
        CohortParticipantDto participantDto = new CohortParticipantDto().id(participantId);
        when(cohortParticipantService.replaceParticipantGroup(cohortId, participantId, assignReq))
                .thenReturn(participantDto);

        ResponseEntity<CohortParticipantDto> replaced =
                controller.replaceCourseCohortParticipantGroup(cohortId, participantId, assignReq);
        assertEquals(HttpStatus.OK, replaced.getStatusCode());
        assertEquals(participantDto, replaced.getBody());

        when(cohortParticipantService.removeParticipantGroup(cohortId, participantId, groupId))
                .thenReturn(participantDto);
        ResponseEntity<CohortParticipantDto> removed =
                controller.removeCourseCohortParticipantGroup(cohortId, participantId, groupId);
        assertEquals(HttpStatus.OK, removed.getStatusCode());
        assertEquals(participantDto, removed.getBody());
    }

    @Test
    void deactivateCourseCohort() {
        ResponseEntity<Void> response = controller.deactivateCourseCohort(cohortId);
        assertEquals(HttpStatus.NO_CONTENT, response.getStatusCode());
        verify(courseCohortService).deactivate(cohortId);
    }

    @Test
    void getCourseCohortMembershipForTargetUserChecksAuthorization() {
        UUID targetUser = UUID.randomUUID();
        when(currentUserProvider.hasAuthority("course.enrollment.read")).thenReturn(false);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> controller.getCourseCohortMembership(cohortId, null, targetUser));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());

        when(courseCohortService.canManageAnyCohort()).thenReturn(true);
        CohortMembershipResponseDto dto = new CohortMembershipResponseDto();
        when(courseCohortService.membership(cohortId, targetUser)).thenReturn(dto);

        ResponseEntity<CohortMembershipResponseDto> res = controller.getCourseCohortMembership(cohortId, null, targetUser);
        assertEquals(HttpStatus.OK, res.getStatusCode());
        assertEquals(dto, res.getBody());

        // Also authorized for ADMIN
        when(courseCohortService.canReadAnyCohort()).thenReturn(true);
        ResponseEntity<CohortMembershipResponseDto> adminRes = controller.getCourseCohortMembership(cohortId, null, targetUser);
        assertEquals(HttpStatus.OK, adminRes.getStatusCode());
        assertEquals(dto, adminRes.getBody());
    }

    @Test
    void getRosterMembershipByInvitationCodeValidation() {
        ResponseStatusException ex1 = assertThrows(ResponseStatusException.class,
                () -> controller.getRosterMembershipByInvitationCode(null, "email@test.com", null));
        assertEquals(HttpStatus.BAD_REQUEST, ex1.getStatusCode());

        ResponseStatusException ex2 = assertThrows(ResponseStatusException.class,
                () -> controller.getRosterMembershipByInvitationCode("  ", "email@test.com", null));
        assertEquals(HttpStatus.BAD_REQUEST, ex2.getStatusCode());

        ResponseStatusException ex3 = assertThrows(ResponseStatusException.class,
                () -> controller.getRosterMembershipByInvitationCode("INV-123", null, null));
        assertEquals(HttpStatus.BAD_REQUEST, ex3.getStatusCode());

        ResponseStatusException ex4 = assertThrows(ResponseStatusException.class,
                () -> controller.getRosterMembershipByInvitationCode("INV-123", "   ", null));
        assertEquals(HttpStatus.BAD_REQUEST, ex4.getStatusCode());
    }

    @Test
    void getCourseCohortProfessorsSortingValidation() {
        // Exceeds max terms
        ResponseStatusException ex1 = assertThrows(ResponseStatusException.class,
                () -> controller.getCourseCohortProfessors(cohortId, 0, 10, "id,asc,extra"));
        assertEquals(HttpStatus.BAD_REQUEST, ex1.getStatusCode());

        // Invalid sort field
        ResponseStatusException ex2 = assertThrows(ResponseStatusException.class,
                () -> controller.getCourseCohortProfessors(cohortId, 0, 10, "unknownField"));
        assertEquals(HttpStatus.BAD_REQUEST, ex2.getStatusCode());

        // Invalid direction
        ResponseStatusException ex3 = assertThrows(ResponseStatusException.class,
                () -> controller.getCourseCohortProfessors(cohortId, 0, 10, "id,invalidDirection"));
        assertEquals(HttpStatus.BAD_REQUEST, ex3.getStatusCode());

        // Valid sorting
        when(courseCohortProfessorService.assignedProfessors(eq(cohortId), any(Pageable.class)))
                .thenReturn(new CourseCohortProfessorPageResponseDto());

        ResponseEntity<?> response = controller.getCourseCohortProfessors(cohortId, 0, 10, "professorId,desc");
        assertEquals(HttpStatus.OK, response.getStatusCode());
    }
}
