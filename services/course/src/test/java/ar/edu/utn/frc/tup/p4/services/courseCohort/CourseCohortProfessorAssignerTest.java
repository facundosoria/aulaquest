package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.clients.UsersProfileClient;
import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.dtos.CohortProfessorAssignmentDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortProfessorRoleDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateCourseCohortRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.external.UserRosterByIdDto;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CourseCohortProfessorAssignerTest {

    @Mock
    private CurrentUserProvider currentUserProvider;

    @Mock
    private UsersProfileClient usersProfileClient;

    private CourseCohortProfessorAssigner assigner;

    @BeforeEach
    void setUp() {
        assigner = new CourseCohortProfessorAssigner(currentUserProvider, usersProfileClient);
    }

    @Test
    void assignsTheProfessorsWhenUsersCannotCheckThem() {
        UUID profId = UUID.randomUUID();
        when(usersProfileClient.fetchRosterByIds(any(), eq(TestOrganization.ID)))
                .thenThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Users service is not available"));

        CourseCohort cohort = new CourseCohort();
        cohort.setCourseBase(new CourseBase(null, null, "Test Course", null, null, null, TestOrganization.ID));
        CreateCourseCohortRequestDto request = new CreateCourseCohortRequestDto()
                .professors(List.of(new CohortProfessorAssignmentDto()
                        .professorId(profId)
                        .role(CohortProfessorRoleDto.PROFESSOR)));

        assigner.assignProfessors(cohort, request, null);

        assertEquals(1, cohort.getProfessors().size());
        assertEquals(profId, cohort.getProfessors().getFirst().getProfessorId());
    }

    @Test
    void refusesAProfessorUsersDoesNotKnowInTheOrganization() {
        UUID profId = UUID.randomUUID();
        when(usersProfileClient.fetchRosterByIds(any(), eq(TestOrganization.ID)))
                .thenReturn(List.of(new UserRosterByIdDto(profId, false, null, null, null, null)));

        CourseCohort cohort = new CourseCohort();
        cohort.setCourseBase(new CourseBase(null, null, "Test Course", null, null, null, TestOrganization.ID));
        CreateCourseCohortRequestDto request = new CreateCourseCohortRequestDto()
                .professors(List.of(new CohortProfessorAssignmentDto()
                        .professorId(profId)
                        .role(CohortProfessorRoleDto.PROFESSOR)));

        ResponseStatusException refused = assertThrows(ResponseStatusException.class,
                () -> assigner.assignProfessors(cohort, request, null));
        assertEquals(HttpStatus.BAD_REQUEST, refused.getStatusCode());
    }

    @Test
    void assignsExplicitProfessorsWithEmail() {
        UUID profId = UUID.randomUUID();
        UUID actingUserId = UUID.randomUUID();
        when(currentUserProvider.hasRole("GESTOR")).thenReturn(true);
        when(usersProfileClient.fetchEmail(profId.toString(), TestOrganization.ID))
                .thenReturn(Optional.of("usuario159@example.com"));
        when(usersProfileClient.fetchEmail(actingUserId.toString(), TestOrganization.ID))
                .thenReturn(Optional.of("usuario151@example.com"));

        CourseCohort cohort = new CourseCohort();
        cohort.setCourseBase(new CourseBase(null, null, "Test Course", null, null, null, TestOrganization.ID));
        CreateCourseCohortRequestDto request = new CreateCourseCohortRequestDto()
                .professors(List.of(new CohortProfessorAssignmentDto()
                        .professorId(profId)
                        .role(CohortProfessorRoleDto.PROFESSOR)));

        assigner.assignProfessors(cohort, request, actingUserId);

        assertEquals(2, cohort.getProfessors().size());
        CourseCohortProfessor p1 = cohort.getProfessors().stream()
                .filter(p -> p.getProfessorId().equals(profId))
                .findFirst()
                .orElseThrow();
        assertEquals("usuario159@example.com", p1.getInstitutionalEmail());
        assertEquals(CohortProfessorRole.PROFESSOR, p1.getRole());

        CourseCohortProfessor pCreator = cohort.getProfessors().stream()
                .filter(p -> p.getProfessorId().equals(actingUserId))
                .findFirst()
                .orElseThrow();
        assertEquals("usuario151@example.com", pCreator.getInstitutionalEmail());
        assertEquals(CohortProfessorRole.GESTOR, pCreator.getRole());
    }

    @Test
    void assignsProfessorsGracefullyWhenEmailClientThrowsOrReturnsEmpty() {
        UUID profId = UUID.randomUUID();
        UUID actingUserId = null;
        when(usersProfileClient.fetchEmail(profId.toString(), TestOrganization.ID))
                .thenThrow(new RuntimeException("timeout"));

        CourseCohort cohort = new CourseCohort();
        cohort.setCourseBase(new CourseBase(null, null, "Test Course", null, null, null, TestOrganization.ID));
        CreateCourseCohortRequestDto request = new CreateCourseCohortRequestDto()
                .professorIds(List.of(profId));

        assigner.assignProfessors(cohort, request, actingUserId);

        assertEquals(1, cohort.getProfessors().size());
        CourseCohortProfessor p1 = cohort.getProfessors().get(0);
        assertEquals(profId, p1.getProfessorId());
        assertNull(p1.getInstitutionalEmail());
    }

    @Test
    void assignsCreatorWhenUsingProfessorIds() {
        UUID profId = UUID.randomUUID();
        UUID actingUserId = UUID.randomUUID();

        when(usersProfileClient.fetchEmail(profId.toString(), TestOrganization.ID))
                .thenReturn(Optional.of("usuario160@example.com"));
        when(usersProfileClient.fetchEmail(actingUserId.toString(), TestOrganization.ID))
                .thenReturn(Optional.of("usuario161@example.com"));

        CourseCohort cohort = new CourseCohort();
        cohort.setCourseBase(new CourseBase(null, null, "Test Course", null, null, null, TestOrganization.ID));
        CreateCourseCohortRequestDto request = new CreateCourseCohortRequestDto()
                .professorIds(List.of(profId));

        assigner.assignProfessors(cohort, request, actingUserId);

        assertEquals(2, cohort.getProfessors().size());
        CourseCohortProfessor pCreator = cohort.getProfessors().stream()
                .filter(p -> p.getProfessorId().equals(actingUserId))
                .findFirst()
                .orElseThrow();
        assertEquals(CohortProfessorRole.PROFESSOR, pCreator.getRole());
        assertEquals("usuario161@example.com", pCreator.getInstitutionalEmail());
    }

    @Test
    void doesNotDuplicateCreatorWhenAlreadyInProfessorIds() {
        UUID actingUserId = UUID.randomUUID();
        CourseCohort cohort = new CourseCohort();
        CreateCourseCohortRequestDto request = new CreateCourseCohortRequestDto()
                .professorIds(List.of(actingUserId));

        assigner.assignProfessors(cohort, request, actingUserId);

        assertEquals(1, cohort.getProfessors().size());
        assertEquals(actingUserId, cohort.getProfessors().get(0).getProfessorId());
    }

    @Test
    void assignsCreatorWhenUsingSingleProfessorId() {
        UUID profId = UUID.randomUUID();
        UUID actingUserId = UUID.randomUUID();
        when(currentUserProvider.hasRole("GESTOR")).thenReturn(true);

        CourseCohort cohort = new CourseCohort();
        CreateCourseCohortRequestDto request = new CreateCourseCohortRequestDto()
                .professorId(profId);

        assigner.assignProfessors(cohort, request, actingUserId);

        assertEquals(2, cohort.getProfessors().size());
        CourseCohortProfessor pCreator = cohort.getProfessors().stream()
                .filter(p -> p.getProfessorId().equals(actingUserId))
                .findFirst()
                .orElseThrow();
        assertEquals(CohortProfessorRole.GESTOR, pCreator.getRole());
    }

    @Test
    void assignsProfessorsFromSettingsFallbackWhenProfessorsFieldIsNull() {
        UUID gestorId = UUID.randomUUID();
        UUID teacherId = UUID.randomUUID();
        UUID actingUserId = gestorId;
        when(currentUserProvider.hasRole("GESTOR")).thenReturn(true);

        CourseCohort cohort = new CourseCohort();
        cohort.setCourseBase(new CourseBase(null, null, "Test Course", null, null, null, TestOrganization.ID));

        Map<String, Object> settings = new HashMap<>();
        settings.put("professors", List.of(
                Map.of("id", gestorId.toString(), "name", "Gestor 5", "role", "GESTOR"),
                Map.of("id", teacherId.toString(), "name", "Profesor 5", "role", "PROFESSOR")
        ));

        CreateCourseCohortRequestDto request = new CreateCourseCohortRequestDto()
                .settings(settings);

        assigner.assignProfessors(cohort, request, actingUserId);

        assertEquals(2, cohort.getProfessors().size());
        CourseCohortProfessor pGestor = cohort.getProfessors().stream()
                .filter(p -> p.getProfessorId().equals(gestorId))
                .findFirst()
                .orElseThrow();
        assertEquals(CohortProfessorRole.GESTOR, pGestor.getRole());

        CourseCohortProfessor pTeacher = cohort.getProfessors().stream()
                .filter(p -> p.getProfessorId().equals(teacherId))
                .findFirst()
                .orElseThrow();
        assertEquals(CohortProfessorRole.PROFESSOR, pTeacher.getRole());
    }

    @Test
    void rejectsUnknownRoleInSettingsProfessors() {
        UUID actingUserId = UUID.randomUUID();
        CourseCohort cohort = new CourseCohort();
        Map<String, Object> settings = Map.of(
                "professors", List.of(Map.of("id", UUID.randomUUID().toString(), "role", "GESTRO"))
        );
        CreateCourseCohortRequestDto request = new CreateCourseCohortRequestDto().settings(settings);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> assigner.assignProfessors(cohort, request, actingUserId));
        assertEquals(400, ex.getStatusCode().value());
    }

    @Test
    void skipsInvalidIdInSettingsProfessorsWithWarning() {
        UUID teacherId = UUID.randomUUID();
        UUID actingUserId = teacherId;
        CourseCohort cohort = new CourseCohort();
        Map<String, Object> settings = Map.of(
                "professors", List.of(
                        Map.of("name", "No Id Prof", "role", "PROFESSOR"),
                        Map.of("id", "not-a-valid-uuid", "role", "PROFESSOR"),
                        Map.of("id", teacherId.toString(), "role", "PROFESSOR")
                )
        );
        CreateCourseCohortRequestDto request = new CreateCourseCohortRequestDto().settings(settings);

        assigner.assignProfessors(cohort, request, actingUserId);

        assertEquals(1, cohort.getProfessors().size());
        assertEquals(teacherId, cohort.getProfessors().get(0).getProfessorId());
    }
}
