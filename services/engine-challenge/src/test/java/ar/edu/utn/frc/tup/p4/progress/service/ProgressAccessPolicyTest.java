package ar.edu.utn.frc.tup.p4.progress.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.shared.error.CourseAccessDeniedException;
import ar.edu.utn.frc.tup.p4.shared.error.CourseNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Unit tests for student enrollment checks in progress authorization. */
@ExtendWith(MockitoExtension.class)
class ProgressAccessPolicyTest {

    @Mock
    private CourseAccessClient courses;

    @Test
    void allowsEnrolledStudentWhenCheckIsEnabled() {
        UUID studentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        when(courses.belongsToStudent(studentId, courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);

        UUID resolved = new ProgressAccessPolicy(courses, true)
                .resolveStudent(studentId, List.of("ROLE_STUDENT"), TestOrganizations.TEST_ORGANIZATION, courseId, null);

        assertEquals(studentId, resolved);
    }

    @Test
    void deniesStudentOutsideRequestedCourseWhenCheckIsEnabled() {
        UUID studentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        when(courses.belongsToStudent(studentId, courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(false);

        assertThrows(CourseAccessDeniedException.class, () -> new ProgressAccessPolicy(courses, true)
                .resolveStudent(studentId, List.of("ROLE_STUDENT"), TestOrganizations.TEST_ORGANIZATION, courseId, null));
    }

    @Test
    void keepsNullCourseRequestsCompatibleWhenCheckIsEnabled() {
        UUID studentId = UUID.randomUUID();

        assertEquals(studentId, new ProgressAccessPolicy(courses, true)
                .resolveStudent(studentId, List.of("ROLE_STUDENT"), TestOrganizations.TEST_ORGANIZATION, null, null));
        verify(courses, never()).belongsToStudent(studentId, null, TestOrganizations.TEST_ORGANIZATION);
    }

    @Test
    void requiresTheCourseContextForProfessorsAndGestoresInsteadOfCallingCoursesWithoutIt() {
        UUID professorId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();

        for (String role : List.of("ROLE_PROFESSOR", "ROLE_GESTOR")) {
            ValidationException failure = assertThrows(ValidationException.class,
                    () -> new ProgressAccessPolicy(courses, true).resolveStudent(professorId, List.of(role),
                            TestOrganizations.TEST_ORGANIZATION, null, studentId));

            assertEquals("courseId", failure.getField());
        }
        verify(courses, never()).belongsToProfessor(professorId, null, TestOrganizations.TEST_ORGANIZATION);
    }

    @Test
    void keepsPreviousBehaviorWhenCheckIsDisabled() {
        UUID studentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();

        assertEquals(studentId, new ProgressAccessPolicy(courses, false)
                .resolveStudent(studentId, List.of("ROLE_STUDENT"), TestOrganizations.TEST_ORGANIZATION, courseId, null));
        verify(courses, never()).belongsToStudent(studentId, courseId, TestOrganizations.TEST_ORGANIZATION);
    }

    @Test
    void allowsAdminToAccessAnyCourseOfTheirOrganization() {
        UUID adminId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        when(courses.belongsToOrganization(courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);

        assertDoesNotThrow(() -> new ProgressAccessPolicy(courses, false)
                .validateCourseAccess(adminId, List.of("ROLE_ADMIN"), TestOrganizations.TEST_ORGANIZATION, courseId));
        verify(courses, never()).belongsToProfessor(adminId, courseId, TestOrganizations.TEST_ORGANIZATION);
    }

    @Test
    void hidesTheCourseOfAnotherOrganizationFromAnAdmin() {
        UUID adminId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        when(courses.belongsToOrganization(courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(false);

        assertThrows(CourseNotFoundException.class, () -> new ProgressAccessPolicy(courses, false)
                .validateCourseAccess(adminId, List.of("ROLE_ADMIN"), TestOrganizations.TEST_ORGANIZATION, courseId));
    }

    @Test
    void allowsAServiceToReadACourseOfItsOrganization() {
        UUID courseId = UUID.randomUUID();
        when(courses.belongsToOrganization(courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);

        assertDoesNotThrow(() -> new ProgressAccessPolicy(courses, false)
                .validateServiceCourseAccess(TestOrganizations.TEST_ORGANIZATION, courseId));
    }

    @Test
    void hidesTheCourseOfAnotherOrganizationFromAService() {
        UUID courseId = UUID.randomUUID();
        when(courses.belongsToOrganization(courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(false);

        assertThrows(CourseNotFoundException.class, () -> new ProgressAccessPolicy(courses, false)
                .validateServiceCourseAccess(TestOrganizations.TEST_ORGANIZATION, courseId));
    }

    @Test
    void allowsAssignedProfessorToAccessCourse() {
        UUID profId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        when(courses.belongsToProfessor(profId, courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);

        assertDoesNotThrow(() -> new ProgressAccessPolicy(courses, false)
                .validateCourseAccess(profId, List.of("ROLE_PROFESSOR"), TestOrganizations.TEST_ORGANIZATION, courseId));
        verify(courses).belongsToProfessor(profId, courseId, TestOrganizations.TEST_ORGANIZATION);
    }

    @Test
    void deniesUnassignedProfessorToAccessCourse() {
        UUID profId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        when(courses.belongsToProfessor(profId, courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(false);

        assertThrows(CourseAccessDeniedException.class, () -> new ProgressAccessPolicy(courses, false)
                .validateCourseAccess(profId, List.of("ROLE_PROFESSOR"), TestOrganizations.TEST_ORGANIZATION, courseId));
    }

    @Test
    void deniesStudentRoleToQueryCourseAttempts() {
        UUID studentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();

        assertThrows(CourseAccessDeniedException.class, () -> new ProgressAccessPolicy(courses, false)
                .validateCourseAccess(studentId, List.of("ROLE_STUDENT"), TestOrganizations.TEST_ORGANIZATION, courseId));
    }

    @Test
    void allowsCourseManagerWithAnActiveMembership() {
        UUID managerId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        when(courses.belongsToProfessor(managerId, courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);
        ProgressAccessPolicy policy = new ProgressAccessPolicy(courses, false);

        assertEquals(studentId, policy.resolveStudent(managerId, List.of("ROLE_GESTOR"), TestOrganizations.TEST_ORGANIZATION, courseId, studentId));
        assertDoesNotThrow(() -> policy.validateCourseAccess(managerId, List.of("ROLE_GESTOR"), TestOrganizations.TEST_ORGANIZATION, courseId));
    }

    @Test
    void deniesCourseManagerOutsideTheRequestedCourse() {
        UUID managerId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        when(courses.belongsToProfessor(managerId, courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(false);
        ProgressAccessPolicy policy = new ProgressAccessPolicy(courses, false);

        assertThrows(CourseAccessDeniedException.class, () -> policy.validateCourseAccess(
                managerId, List.of("ROLE_GESTOR"), TestOrganizations.TEST_ORGANIZATION, courseId));
        assertThrows(CourseAccessDeniedException.class, () -> policy.resolveStudent(
                managerId, List.of("ROLE_GESTOR"), TestOrganizations.TEST_ORGANIZATION, courseId, studentId));
    }

    @Test
    void allowsAdminToResolveStudentWithOrWithoutTarget() {
        UUID adminId = UUID.randomUUID();
        UUID targetId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        ProgressAccessPolicy policy = new ProgressAccessPolicy(courses, false);

        assertEquals(targetId, policy.resolveStudent(adminId, List.of("ROLE_ADMIN"), TestOrganizations.TEST_ORGANIZATION, courseId, targetId));
        assertEquals(adminId, policy.resolveStudent(adminId, List.of("ROLE_ADMIN"), TestOrganizations.TEST_ORGANIZATION, courseId, null));
    }

    @Test
    void deniesUnauthorizedRoleToResolveStudent() {
        UUID userId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        ProgressAccessPolicy policy = new ProgressAccessPolicy(courses, false);

        assertThrows(CourseAccessDeniedException.class, () -> policy.resolveStudent(
                userId, List.of("ROLE_USER"), TestOrganizations.TEST_ORGANIZATION, courseId, null));
    }

    @Test
    void deniesStudentQueryingAnotherStudent() {
        UUID studentId = UUID.randomUUID();
        UUID otherStudentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        ProgressAccessPolicy policy = new ProgressAccessPolicy(courses, false);

        assertThrows(CourseAccessDeniedException.class, () -> policy.resolveStudent(
                studentId, List.of("ROLE_STUDENT"), TestOrganizations.TEST_ORGANIZATION, courseId, otherStudentId));
    }

    @Test
    void deniesProfessorQueryingWithoutTargetStudent() {
        UUID profId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        when(courses.belongsToProfessor(profId, courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);
        ProgressAccessPolicy policy = new ProgressAccessPolicy(courses, false);

        assertThrows(CourseAccessDeniedException.class, () -> policy.resolveStudent(
                profId, List.of("ROLE_PROFESSOR"), TestOrganizations.TEST_ORGANIZATION, courseId, null));
    }

    @Test
    void allowsMultiRoleCourseManagerToQueryOtherStudentWhenAssigned() {
        UUID managerId = UUID.randomUUID();
        UUID otherStudentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        when(courses.belongsToProfessor(managerId, courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);
        ProgressAccessPolicy policy = new ProgressAccessPolicy(courses, false);

        UUID resolved = policy.resolveStudent(
                managerId, List.of("ROLE_GESTOR", "ROLE_STUDENT"), TestOrganizations.TEST_ORGANIZATION, courseId, otherStudentId);

        assertEquals(otherStudentId, resolved);
    }

    @Test
    void deniesMultiRoleCourseManagerWhenNotAssignedToCourse() {
        UUID managerId = UUID.randomUUID();
        UUID otherStudentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        when(courses.belongsToProfessor(managerId, courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(false);
        ProgressAccessPolicy policy = new ProgressAccessPolicy(courses, false);

        CourseAccessDeniedException exception = assertThrows(CourseAccessDeniedException.class, () -> policy.resolveStudent(
                managerId, List.of("ROLE_GESTOR", "ROLE_STUDENT"), TestOrganizations.TEST_ORGANIZATION, courseId, otherStudentId));

        assertEquals("Professor is not assigned to the requested course", exception.getMessage());
    }

    @Test
    void allowsMultiRoleProfessorToQueryOtherStudentWhenAssigned() {
        UUID profId = UUID.randomUUID();
        UUID otherStudentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        when(courses.belongsToProfessor(profId, courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);
        ProgressAccessPolicy policy = new ProgressAccessPolicy(courses, false);

        UUID resolved = policy.resolveStudent(
                profId, List.of("ROLE_PROFESSOR", "ROLE_STUDENT"), TestOrganizations.TEST_ORGANIZATION, courseId, otherStudentId);

        assertEquals(otherStudentId, resolved);
    }

    @Test
    void allowsMultiRoleAdminToQueryTargetStudent() {
        UUID adminId = UUID.randomUUID();
        UUID targetStudentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        ProgressAccessPolicy policy = new ProgressAccessPolicy(courses, false);

        UUID resolved = policy.resolveStudent(
                adminId, List.of("ROLE_ADMIN", "ROLE_STUDENT"), TestOrganizations.TEST_ORGANIZATION, courseId, targetStudentId);

        assertEquals(targetStudentId, resolved);
        verify(courses, never()).belongsToProfessor(adminId, courseId, TestOrganizations.TEST_ORGANIZATION);
    }
}
