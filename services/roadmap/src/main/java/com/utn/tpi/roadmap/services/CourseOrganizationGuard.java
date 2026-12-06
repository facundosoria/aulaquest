package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.organization.OrganizationContext;

import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.web.ApiException;
import org.springframework.http.HttpStatus;

import java.util.UUID;

/** Hides a Course cohort that Courses does not expose to the request organization. */
public final class CourseOrganizationGuard {

    private CourseOrganizationGuard() {
    }

    /**
     * Requires the cohort to be visible in the current organization when one is bound.
     * @param courses Courses client used to verify the cohort scope
     * @param courseCohortId cohort from the request path
     */
    public static void requireVisible(CohortOwnershipClient courses, UUID courseCohortId) {
        OrganizationContext.current().ifPresent(organizationId -> {
            if (!courses.isInOrganization(courseCohortId, organizationId)) {
                throw new ApiException(HttpStatus.NOT_FOUND, "roadmap.not-found", courseCohortId);
            }
        });
    }
}
