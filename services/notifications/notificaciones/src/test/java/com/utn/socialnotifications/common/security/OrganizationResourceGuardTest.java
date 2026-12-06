package com.utn.socialnotifications.common.security;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.authz.ResourceOrgGuard;
import com.utn.socialnotifications.chat.course.service.CourseProjectionService;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class OrganizationResourceGuardTest {

    @Test
    void alwaysChecksPersistedCourseOwnership() {
        CourseProjectionService courses = mock(CourseProjectionService.class);
        ResourceOrgGuard resourceGuard = mock(ResourceOrgGuard.class);

        UUID courseId = UUID.randomUUID();
        UUID organizationId = UUID.randomUUID();
        when(courses.ownerOf(courseId)).thenReturn(Optional.of(organizationId));

        new OrganizationResourceGuard(new OrganizationContext(), resourceGuard, courses).requireCourse(courseId);

        verify(courses).ownerOf(courseId);
        verify(resourceGuard).require(organizationId);
    }

    @Test
    void checksThePersistedCourseOrganization() {
        CourseProjectionService courses = mock(CourseProjectionService.class);
        ResourceOrgGuard resourceGuard = mock(ResourceOrgGuard.class);
        UUID courseId = UUID.randomUUID();
        UUID organizationId = UUID.randomUUID();
        when(courses.ownerOf(courseId)).thenReturn(Optional.of(organizationId));

        new OrganizationResourceGuard(new OrganizationContext(), resourceGuard, courses).requireCourse(courseId);

        verify(resourceGuard).require(organizationId);
    }

    @Test
    void hidesCoursesThatAreNotProjected() {
        CourseProjectionService courses = mock(CourseProjectionService.class);
        UUID courseId = UUID.randomUUID();
        when(courses.ownerOf(courseId)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> new OrganizationResourceGuard(
                new OrganizationContext(), mock(ResourceOrgGuard.class), courses).requireCourse(courseId));
    }
}
