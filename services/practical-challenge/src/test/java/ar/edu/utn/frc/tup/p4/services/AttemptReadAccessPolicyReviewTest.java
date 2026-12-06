package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The public review exchange has no gateway organization headers; the ticket binds the teacher. */
class AttemptReadAccessPolicyReviewTest {

    private static final String TEACHER = "teacher-1";

    private static final String COHORT = "cohort-1";

    private final TeachingCourseAccessPolicy teaching = mock(TeachingCourseAccessPolicy.class);

    private final OrganizationAccess organization = mock(OrganizationAccess.class);

    private final AttemptReadAccessPolicy policy = new AttemptReadAccessPolicy(teaching);

    @BeforeEach
    void setUp() {
        policy.setOrganizationAccess(organization);
    }

    @Test
    void checksTheTeachingAssignmentWithoutTheRequestOrganization() {
        AttemptEntity attempt = attempt();
        when(teaching.isActiveTeacherOf(TEACHER, COHORT)).thenReturn(true);

        policy.authorizeReview(attempt, TEACHER);

        verify(teaching).isActiveTeacherOf(TEACHER, COHORT);
        verify(organization, never()).requireAttempt(any());
    }

    @Test
    void refusesACallerWhoDoesNotTeachTheCohort() {
        AttemptEntity attempt = attempt();
        when(teaching.isActiveTeacherOf(TEACHER, COHORT)).thenReturn(false);

        assertThatThrownBy(() -> policy.authorizeReview(attempt, TEACHER))
                .isInstanceOf(AssessmentAccessDeniedException.class);
        verify(organization, never()).requireAttempt(any());
    }

    private static AttemptEntity attempt() {
        return AttemptEntity.builder().id("attempt-1").courseCohortId(COHORT).build();
    }
}
