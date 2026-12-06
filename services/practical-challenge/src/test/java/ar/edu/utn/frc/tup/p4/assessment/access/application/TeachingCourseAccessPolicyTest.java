package ar.edu.utn.frc.tup.p4.assessment.access.application;

import ar.edu.utn.frc.tup.p4.assessment.access.domain.exception.TeachingMembershipUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** The shared course check of the teacher-facing reads (issue #76, story #6341). */
class TeachingCourseAccessPolicyTest {

    private static final String COHORT = "cohort-1";

    private static final String TEACHER = "teacher-1";

    private final TeachingMembershipPort membership = mock(TeachingMembershipPort.class);

    private final TeachingCourseAccessPolicy policy = new TeachingCourseAccessPolicy(membership);

    private void confirmed(String role) {
        when(membership.teachingMembershipOf(COHORT, TEACHER)).thenReturn(Optional.of(
                new TeachingMembershipPort.TeachingMembership(COHORT, TEACHER,
                        TeachingMembershipPort.TeachingRole.valueOf(role))));
    }

    @Test
    void allowsAnAssignedProfessorAndAReadOnlyTeacher() {
        confirmed("PROFESSOR");
        assertThat(policy.isActiveTeacherOf(TEACHER, COHORT)).isTrue();

        confirmed("PROFESSOR_READ_ONLY");
        assertThat(policy.isActiveTeacherOf(TEACHER, COHORT)).isTrue();
    }

    @Test
    void allowsOnlyAnAssignedProfessorToWrite() {
        confirmed("PROFESSOR");
        assertThat(policy.isActiveWriterOf(TEACHER, COHORT)).isTrue();

        confirmed("PROFESSOR_READ_ONLY");
        assertThat(policy.isActiveWriterOf(TEACHER, COHORT)).isFalse();

        confirmed("GESTOR");
        assertThat(policy.isActiveWriterOf(TEACHER, COHORT)).isFalse();
    }

    @Test
    void deniesBlankIdentitiesForWritesWithoutQueryingTheCourseSource() {
        assertThat(policy.isActiveWriterOf("", COHORT)).isFalse();
        assertThat(policy.isActiveWriterOf(TEACHER, null)).isFalse();
        assertThat(policy.isActiveWriterOf(null, " ")).isFalse();
        verifyNoInteractions(membership);
    }

    @Test
    void deniesAnUnconfirmedAssignment() {
        when(membership.teachingMembershipOf(COHORT, TEACHER)).thenReturn(Optional.empty());

        assertThat(policy.isActiveTeacherOf(TEACHER, COHORT)).isFalse();
    }

    @Test
    void deniesTheGestorRoleInThisIncrement() {
        confirmed("GESTOR");

        assertThat(policy.isActiveTeacherOf(TEACHER, COHORT)).isFalse();
    }

    @Test
    void deniesBlankIdentitiesWithoutQueryingTheCourseSource() {
        assertThat(policy.isActiveTeacherOf("", COHORT)).isFalse();
        assertThat(policy.isActiveTeacherOf(TEACHER, null)).isFalse();
        assertThat(policy.isActiveTeacherOf(null, " ")).isFalse();
        verifyNoInteractions(membership);
    }

    @Test
    void deniesAnAttemptWithoutACohortForEveryTeacher() {
        assertThat(policy.isActiveTeacherOf(TEACHER, null)).isFalse();
        verifyNoInteractions(membership);
    }

    @Test
    void propagatesAnUnavailableCourseSourceInsteadOfDenying() {
        when(membership.teachingMembershipOf(COHORT, TEACHER))
                .thenThrow(new TeachingMembershipUnavailableException(new RuntimeException("source down")));

        assertThatThrownBy(() -> policy.isActiveTeacherOf(TEACHER, COHORT))
                .isInstanceOf(TeachingMembershipUnavailableException.class);
    }
}
