package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.EvidenceAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import org.junit.jupiter.api.Test;
import java.util.Set;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Checks resource authorization after the endpoint permission has been granted. */
class PermissionResourceAccessTest {
    @Test
    void ownerWithoutLegacyStudentRoleCanReadButAnotherPersonCannot() {
        var teaching = mock(TeachingCourseAccessPolicy.class);
        var policy = new AttemptReadAccessPolicy(teaching);
        var attempt = mock(AttemptEntity.class);
        when(attempt.getStudentId()).thenReturn("owner");
        when(attempt.getCourseCohortId()).thenReturn("cohort");
        policy.authorize(attempt, "owner", false, false, AttemptReadAccessPolicy.NonOwnerAnswer.NOT_FOUND);
        assertThatThrownBy(() -> policy.authorize(attempt, "other", false, false,
                AttemptReadAccessPolicy.NonOwnerAnswer.NOT_FOUND)).isInstanceOf(AssessmentAccessDeniedException.class);
    }

    @Test
    void evidencePermissionStillRequiresTeachingMembershipInEveryMode() {
        var teaching = mock(TeachingCourseAccessPolicy.class);
        var policy = new EvidenceAccessPolicy(teaching);
        var attempt = mock(AttemptEntity.class);
        when(attempt.getCourseCohortId()).thenReturn("cohort");
        for (var mode : AuthzProperties.Mode.values()) {
            var properties = new AuthzProperties();
            properties.setMode(mode);
            policy.setAuthzProperties(properties);
            when(teaching.isActiveTeacherOf("teacher", "cohort")).thenReturn(false);
            assertThat(policy.canReadEvidence("teacher", Set.of("ROLE_PROFESSOR"), attempt)).isFalse();
            when(teaching.isActiveTeacherOf("teacher", "cohort")).thenReturn(true);
            assertThat(policy.canReadEvidence("teacher", Set.of("ROLE_PROFESSOR"), attempt)).isTrue();
            assertThat(policy.canReadEvidence("teacher", Set.of("ROLE_PERSON"), attempt))
                    .isEqualTo(mode == AuthzProperties.Mode.ON);
        }
    }
}
