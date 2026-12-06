package com.utn.socialnotifications.chat.moderation.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

/**
 * Unit tests for {@link ProjectionCohortOrganizationResolver}.
 */
@DisplayName("Cohort organization resolver")
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.AvoidDuplicateLiterals"})
class ProjectionCohortOrganizationResolverTest {

    private CourseProjectionRepository courses;
    private ProjectionCohortOrganizationResolver resolver;

    @BeforeEach
    void setUp() {
        courses = Mockito.mock(CourseProjectionRepository.class);
        resolver = new ProjectionCohortOrganizationResolver(courses);
    }

    @Test
    @DisplayName("Should return the organization that owns the cohort")
    void shouldReturnTheOwningOrganization() {
        final UUID cohortId = UUID.randomUUID();
        final UUID organizationId = UUID.randomUUID();
        Mockito.when(courses.findById(cohortId)).thenReturn(Optional.of(
                new CourseProjection(cohortId, organizationId, CourseStatus.ACTIVE, Instant.now())));

        assertEquals(Optional.of(organizationId), resolver.organizationOf(cohortId.toString()));
    }

    @Test
    @DisplayName("Should ignore blanks around the identifier")
    void shouldIgnoreBlanksAroundTheIdentifier() {
        final UUID cohortId = UUID.randomUUID();
        final UUID organizationId = UUID.randomUUID();
        Mockito.when(courses.findById(cohortId)).thenReturn(Optional.of(
                new CourseProjection(cohortId, organizationId, CourseStatus.ACTIVE, Instant.now())));

        assertEquals(Optional.of(organizationId), resolver.organizationOf("  " + cohortId + " "));
    }

    @Test
    @DisplayName("Should return empty when the cohort is not in the projection")
    void shouldReturnEmptyForAnUnknownCohort() {
        final UUID cohortId = UUID.randomUUID();
        Mockito.when(courses.findById(cohortId)).thenReturn(Optional.empty());

        assertTrue(resolver.organizationOf(cohortId.toString()).isEmpty());
    }

    @Test
    @DisplayName("Should return empty, without a query, for a missing or malformed identifier")
    void shouldReturnEmptyWithoutQueryingForABadIdentifier() {
        assertTrue(resolver.organizationOf(null).isEmpty());
        assertTrue(resolver.organizationOf("").isEmpty());
        assertTrue(resolver.organizationOf("   ").isEmpty());
        assertTrue(resolver.organizationOf("not-a-uuid").isEmpty());
        Mockito.verifyNoInteractions(courses);
    }
}
