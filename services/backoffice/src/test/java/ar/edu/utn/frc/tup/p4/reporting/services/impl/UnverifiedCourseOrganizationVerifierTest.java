package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.common.exceptions.ExternalServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.CourseSummaryItemDto;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The verifier of the mode off: it accepts every course as sent and calls
 * nobody. It has no collaborator, so it cannot reach course-service.
 */
@Tag("unit")
@DisplayName("UnverifiedCourseOrganizationVerifier")
class UnverifiedCourseOrganizationVerifierTest {

    @Test
    @DisplayName("Every course is accepted as sent, once per id, without any lookup")
    void requireAllInOrganization_anyCourse_isReturnedAsSent() {
        // GIVEN
        UnverifiedCourseOrganizationVerifier verifier = new UnverifiedCourseOrganizationVerifier();
        CourseSummaryItemDto notChecked = CourseSummaryItemDto.builder().id("not-checked").name("A").build();
        CourseSummaryItemDto course = CourseSummaryItemDto.builder()
                .id("40000000-0000-4000-8000-000000000004").name("B").build();

        // WHEN
        List<CourseSummaryItemDto> accepted = verifier.requireAllInOrganization(
                List.of(notChecked, course, notChecked), TestOrganizations.ORGANIZATION_ID);

        // THEN
        assertThat(accepted).containsExactly(notChecked, course);
    }

    @Test
    @DisplayName("Without course-service the organization catalog cannot be listed: 503")
    void listOrganizationCoursesForPeriod_anyPeriod_throwsUnavailable() {
        // GIVEN
        UnverifiedCourseOrganizationVerifier verifier = new UnverifiedCourseOrganizationVerifier();

        // WHEN
        ExternalServiceUnavailableException exception = assertThrows(ExternalServiceUnavailableException.class,
                () -> verifier.listOrganizationCoursesForPeriod(TestOrganizations.ORGANIZATION_ID,
                        LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31)));

        // THEN
        assertEquals(503, exception.getStatusCode().value());
    }
}
