package ar.edu.utn.frc.tup.p4.reporting.consumers;

import ar.edu.utn.frc.tup.p4.reporting.entities.CourseOrganization;
import ar.edu.utn.frc.tup.p4.reporting.repositories.CourseOrganizationRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CourseOrganizationGuardTest {

    @Mock
    private CourseOrganizationRepository repository;

    @Test
    void matchesKnownCourse_unknownCourse_rejectsEvent() throws Exception {
        // GIVEN
        UUID organizationId = UUID.randomUUID();
        JsonNode payload = new ObjectMapper().readTree("{\"course_id\":\"course-1\"}");
        when(repository.findById("course-1")).thenReturn(Optional.empty());

        // WHEN
        boolean accepted = new CourseOrganizationGuard(repository).matchesKnownCourse(payload, organizationId);

        // THEN
        assertFalse(accepted);
    }

    @Test
    void matchesKnownCourse_knownOwner_acceptsEvent() throws Exception {
        // GIVEN
        UUID organizationId = UUID.randomUUID();
        JsonNode payload = new ObjectMapper().readTree("{\"course_id\":\"course-1\"}");
        CourseOrganization course = new CourseOrganization();
        course.setOrganizationId(organizationId);
        when(repository.findById("course-1")).thenReturn(Optional.of(course));

        // WHEN
        boolean accepted = new CourseOrganizationGuard(repository).matchesKnownCourse(payload, organizationId);

        // THEN
        assertTrue(accepted);
    }

    @Test
    void isForeignCourse_detectsOnlyConflictingOwner() {
        // GIVEN
        UUID organizationId = UUID.randomUUID();
        UUID otherOrgId = UUID.randomUUID();
        CourseOrganization same = new CourseOrganization();
        same.setOrganizationId(organizationId);
        CourseOrganization foreign = new CourseOrganization();
        foreign.setOrganizationId(otherOrgId);
        CourseOrganizationGuard guard = new CourseOrganizationGuard(repository);
        when(repository.findById("course-same")).thenReturn(Optional.of(same));
        when(repository.findById("course-other")).thenReturn(Optional.of(foreign));
        when(repository.findById("course-new")).thenReturn(Optional.empty());

        // WHEN / THEN
        assertFalse(guard.isForeignCourse(null, organizationId));
        assertFalse(guard.isForeignCourse("  ", organizationId));
        assertFalse(guard.isForeignCourse("course-other", null));
        assertFalse(guard.isForeignCourse("course-new", organizationId));
        assertFalse(guard.isForeignCourse("course-same", organizationId));
        assertTrue(guard.isForeignCourse(" course-other ", organizationId));
    }
}
