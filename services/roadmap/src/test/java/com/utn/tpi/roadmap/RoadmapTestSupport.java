package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

/** Shared Gateway identity and organization fixtures for roadmap integration tests. */
final class RoadmapTestSupport {

    private RoadmapTestSupport() {
    }

    /** Builds a user request with the default organization supplied by the Gateway. */
    static RequestPostProcessor actingAs(String role, UUID userId) {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-User-Id", userId.toString());
            request.addHeader("X-User-Roles", role);
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            return request;
        };
    }

    /** Allows test cohorts through the organization guard for the default test tenant. */
    static void allowTestOrganization(CohortOwnershipClient ownership) {
        lenient().when(ownership.isInOrganization(any(UUID.class), eq(TestOrganization.ID)))
                .thenReturn(true);
    }
}
