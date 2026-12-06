package com.utn.socialnotifications.chat.incident.exception;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Why a reviewer may not open an incident. */
class IncidentAccessDeniedExceptionTest {

    @Test
    void aProfessorOutsideTheCourseIsToldWhichCourse() {
        final UUID course = UUID.randomUUID();

        final IncidentAccessDeniedException refused = IncidentAccessDeniedException.notCourseTeacher(course);

        assertThat(refused.getMessage()).contains("not enrolled as teacher");
        assertThat(refused.status().value()).isEqualTo(403);
        assertThat(String.valueOf(refused.params().get("courseId"))).isEqualTo(course.toString());
    }

    @Test
    void anyOtherRoleIsToldWhichRolesMayReview() {
        assertThat(IncidentAccessDeniedException.reviewerRoleRequired().getMessage())
                .contains("PROFESSOR or ADMIN");
    }
}
