package com.utn.tpi.roadmap.common.organization;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.services.CourseOrganizationGuard;

import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.web.ApiException;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Organization visibility for course cohorts. */
class CourseOrganizationGuardTest {

    private static final UUID ORGANIZATION = TestOrganization.ID;

    @Test
    void skipsTheCheckWhenNoOrganizationIsBound() {
        CohortOwnershipClient courses = mock(CohortOwnershipClient.class);

        CourseOrganizationGuard.requireVisible(courses, UUID.randomUUID());

        verify(courses, never()).isInOrganization(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void acceptsACohortVisibleInTheCurrentOrganization() {
        CohortOwnershipClient courses = mock(CohortOwnershipClient.class);
        UUID cohort = UUID.randomUUID();
        when(courses.isInOrganization(cohort, ORGANIZATION)).thenReturn(true);

        OrganizationContext.withOrganization(ORGANIZATION, () -> CourseOrganizationGuard.requireVisible(courses, cohort));

        verify(courses).isInOrganization(cohort, ORGANIZATION);
    }

    @Test
    void hidesACohortFromAnotherOrganization() {
        CohortOwnershipClient courses = mock(CohortOwnershipClient.class);
        UUID cohort = UUID.randomUUID();
        when(courses.isInOrganization(cohort, ORGANIZATION)).thenReturn(false);

        assertThatThrownBy(() -> OrganizationContext.withOrganization(ORGANIZATION,
                () -> CourseOrganizationGuard.requireVisible(courses, cohort)))
                .isInstanceOf(ApiException.class)
                .extracting(error -> ((ApiException) error).getStatusCode())
                .isEqualTo(org.springframework.http.HttpStatus.NOT_FOUND);
    }
}
