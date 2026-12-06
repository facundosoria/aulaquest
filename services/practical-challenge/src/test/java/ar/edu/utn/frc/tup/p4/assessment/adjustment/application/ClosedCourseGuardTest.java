package ar.edu.utn.frc.tup.p4.assessment.adjustment.application;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.CourseCohortUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentConflictException;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure.CourseCohortProperties;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** A grade is adjusted only while the course of the attempt is open. */
class ClosedCourseGuardTest {

    private static final String COHORT = "cohort-1";

    private final CourseCohortPort cohorts = mock(CourseCohortPort.class);

    private ClosedCourseGuard guard(boolean enabled) {
        return new ClosedCourseGuard(cohorts, new CourseCohortProperties(enabled,
                "/api/course/course-cohorts/{courseCohortId}", "course-service", "course.cohorts.read"));
    }

    @Test
    void anOpenCourseAllowsTheAdjustment() {
        when(cohorts.isClosed(COHORT)).thenReturn(false);

        assertThatCode(() -> guard(true).assertOpen(COHORT)).doesNotThrowAnyException();
    }

    @Test
    void aClosedCourseRejectsTheAdjustment() {
        when(cohorts.isClosed(COHORT)).thenReturn(true);

        assertThatThrownBy(() -> guard(true).assertOpen(COHORT))
                .isInstanceOf(GradeAdjustmentConflictException.class)
                .hasMessage(ClosedCourseGuard.CLOSED_MESSAGE);
    }

    @Test
    void anOutageIsNotReadAsAnOpenCourse() {
        when(cohorts.isClosed(COHORT)).thenThrow(new CourseCohortUnavailableException(new IllegalStateException()));

        assertThatThrownBy(() -> guard(true).assertOpen(COHORT)).isInstanceOf(CourseCohortUnavailableException.class);
    }

    @Test
    void theCheckIsSkippedWhenItIsOff() {
        guard(false).assertOpen(COHORT);

        verifyNoInteractions(cohorts);
    }

    @Test
    void anAttemptWithoutACohortIsNotChecked() {
        guard(true).assertOpen(null);
        guard(true).assertOpen(" ");

        verifyNoInteractions(cohorts);
    }
}
