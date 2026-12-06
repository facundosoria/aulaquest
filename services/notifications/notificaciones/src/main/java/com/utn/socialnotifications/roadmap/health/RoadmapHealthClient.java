package com.utn.socialnotifications.roadmap.health;

import java.util.UUID;

/**
 * Reads the individual health snapshot owned by Roadmap.
 *
 * <p>The client deliberately does not expose a cohort or paginated variant. Callers that need
 * polling can schedule individual calls and keep the nullable optional values unchanged.</p>
 */
public interface RoadmapHealthClient {

    /**
     * Reads one student's health for one course.
     *
     * @param courseId course identifier.
     * @param organizationId organization that owns the course.
     * @param studentId student identifier.
     * @return latest Roadmap snapshot.
     */
    RoadmapHealthResponse getHealth(UUID courseId, UUID organizationId, UUID studentId);
}
