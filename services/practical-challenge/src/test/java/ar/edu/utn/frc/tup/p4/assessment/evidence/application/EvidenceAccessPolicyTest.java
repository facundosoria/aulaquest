package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.beans.factory.NoSuchBeanDefinitionException;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;

import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** The v1 authorization matrix of TML-021 with the confirmed course source (issue #76). */
class EvidenceAccessPolicyTest {

    private static final String COHORT = "cohort-1";

    private static final String PROFESSOR = "prof-1";

    private final TeachingMembershipPort membership = mock(TeachingMembershipPort.class);

    private final EvidenceAccessPolicy policy = new EvidenceAccessPolicy(new TeachingCourseAccessPolicy(membership));

    private AttemptEntity attempt() {
        return AttemptEntity.builder().id("attempt-1").courseCohortId(COHORT).build();
    }

    @Test
    void runtimeRequiresTheStartersAuthorizationSettings() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.registerBean(TeachingCourseAccessPolicy.class, () -> new TeachingCourseAccessPolicy(membership));
            context.register(EvidenceAccessPolicy.class);
            assertThatThrownBy(context::refresh).hasRootCauseInstanceOf(NoSuchBeanDefinitionException.class);
        }
    }

    private void confirmed(String role) {
        when(membership.teachingMembershipOf(COHORT, PROFESSOR)).thenReturn(Optional.of(
                new TeachingMembershipPort.TeachingMembership(COHORT, PROFESSOR,
                        TeachingMembershipPort.TeachingRole.valueOf(role))));
    }

    @Test
    void allowsAnAssignedProfessorAndAReadOnlyTeacher() {
        confirmed("PROFESSOR");
        assertThat(policy.canReadEvidence(PROFESSOR, Set.of("ROLE_PROFESSOR"), attempt())).isTrue();

        confirmed("PROFESSOR_READ_ONLY");
        assertThat(policy.canReadEvidence(PROFESSOR, Set.of("ROLE_PROFESSOR"), attempt())).isTrue();
    }

    @Test
    void deniesAProfessorOfAnotherCohortOrAnInactiveAssignment() {
        when(membership.teachingMembershipOf(COHORT, PROFESSOR)).thenReturn(Optional.empty());

        assertThat(policy.canReadEvidence(PROFESSOR, Set.of("ROLE_PROFESSOR"), attempt())).isFalse();
    }

    @Test
    void deniesTheGestorTeachingRoleInThisIncrement() {
        confirmed("GESTOR");

        assertThat(policy.canReadEvidence(PROFESSOR, Set.of("ROLE_PROFESSOR"), attempt())).isFalse();
    }

    @Test
    void deniesAStudentEvenWhenItOwnsTheAttempt() {
        assertThat(policy.canReadEvidence("student-1", Set.of("ROLE_STUDENT"), attempt())).isFalse();
        verifyNoInteractions(membership);
    }

    @Test
    void deniesAnonymousCallers() {
        assertThat(policy.canReadEvidence("", Set.of(), attempt())).isFalse();
        verifyNoInteractions(membership);
    }

    @Test
    void deniesMachineToServiceCallers() {
        assertThat(policy.canReadEvidence("svc-1", Set.of("ROLE_MS"), attempt())).isFalse();
        verifyNoInteractions(membership);
    }

    @Test
    void deniesAdminAndGestorUntilTheSeparateIncrement() {
        assertThat(policy.canReadEvidence("admin-1", Set.of("ROLE_ADMIN"), attempt())).isFalse();
        assertThat(policy.canReadEvidence("gestor-1", Set.of("ROLE_GESTOR"), attempt())).isFalse();
        verifyNoInteractions(membership);
    }

    @Test
    void deniesWhenTheAttemptHasNoCohortIdentity() {
        AttemptEntity legacy = AttemptEntity.builder().id("attempt-2").build();

        assertThat(policy.canReadEvidence(PROFESSOR, Set.of("ROLE_PROFESSOR"), legacy)).isFalse();
        verifyNoInteractions(membership);
    }
}
