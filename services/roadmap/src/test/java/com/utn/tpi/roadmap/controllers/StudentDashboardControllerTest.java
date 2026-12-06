package com.utn.tpi.roadmap.controllers;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.security.SecurityConfig;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.StudentDashboardDtos.StudentXpTimeline;
import com.utn.tpi.roadmap.dtos.StudentDashboardDtos.XpPoint;
import com.utn.tpi.roadmap.services.EnrollmentResolver;
import com.utn.tpi.roadmap.services.RoadmapAuthorizationService;
import com.utn.tpi.roadmap.services.dashboard.StudentXpTimelineService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import com.utn.tpi.roadmap.security.LegacyRolePlatformAccess;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Real security filters without the dev profile; no service identity is granted access. */
@WebMvcTest(StudentDashboardController.class)
@Import({SecurityConfig.class, LegacyRolePlatformAccess.class})
@EnableWebSecurity
class StudentDashboardControllerTest {
    @Autowired
    private MockMvc mvc;
    @MockitoBean
    private StudentXpTimelineService timelines;
    @MockitoBean
    private EnrollmentResolver enrollments;
    @MockitoBean
    private CohortOwnershipClient ownership;
    @MockitoBean
    private RoadmapAuthorizationService authorization;
    @MockitoBean
    private Clock clock;
    private final UUID course = UUID.randomUUID();
    private final UUID student = UUID.randomUUID();
    private final LocalDate from = LocalDate.parse("2026-10-01");
    private final LocalDate to = LocalDate.parse("2026-10-23");

    @BeforeEach
    void response() {
        when(timelines.timelineOf(course, student, from, to)).thenReturn(new StudentXpTimeline(
                Instant.parse("2026-10-23T15:00:00Z"), "week", from, to, "AVAILABLE",
                List.of(new XpPoint("2026-W40", 120))));
    }

    @Test
    void ownStudentGetsWrappedSnakeCaseTimelineWithoutDevProfile() throws Exception {
        mvc.perform(as(student, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.generated_at").value("2026-10-23T15:00:00Z"))
                .andExpect(jsonPath("$.data.points[0].xp").value(120))
                .andExpect(content().string(not(containsString("student_id"))))
                .andExpect(content().string(not(containsString("generatedAt"))));
        verify(enrollments).requireEnrolled(course, student);
        verify(authorization).requireStudentProgressRead();
        verifyNoInteractions(ownership);
    }

    @Test
    void cannotReadAnotherStudent() throws Exception {
        doThrow(new AccessDeniedException("progress.read")).when(authorization).requireDashboardRead();
        mvc.perform(as(UUID.randomUUID(), "STUDENT")).andExpect(status().isForbidden());
        verifyNoInteractions(timelines, enrollments, ownership);
    }

    @Test
    void professorMustOwnTheCohortBeforeReadingData() throws Exception {
        mvc.perform(as(UUID.randomUUID(), "PROFESSOR")).andExpect(status().isForbidden());
        verifyNoInteractions(timelines, enrollments);
    }

    @Test
    void ownerProfessorCanReadAnEnrolledStudent() throws Exception {
        UUID teacher = UUID.randomUUID();
        when(ownership.isOwner(teacher, course)).thenReturn(true);
        mvc.perform(as(teacher, "PROFESSOR")).andExpect(status().isOk());
        verify(enrollments).requireEnrolled(course, student);
        verify(authorization).requireDashboardRead();
    }

    @Test
    void platformStaffCanReadWithoutCallingOwnership() throws Exception {
        mvc.perform(as(UUID.randomUUID(), "ADMIN")).andExpect(status().isOk());
        mvc.perform(as(UUID.randomUUID(), "GESTOR")).andExpect(status().isOk());
        verifyNoInteractions(ownership);
    }

    @Test
    void missingIdentityCannotRead() throws Exception {
        mvc.perform(request()).andExpect(status().isUnauthorized());
        verifyNoInteractions(timelines, enrollments, ownership);
    }

    @Test
    void serviceCannotReadPersonalDataEvenWithProgressScope() throws Exception {
        mvc.perform(request().header("X-Principal-Type", "service").header("X-Organization-Id", com.utn.tpi.roadmap.support.TestOrganization.ID.toString()).header("X-Service-Id", "backoffice-service")
                .header("X-Service-Scopes", "roadmap.progress.read")).andExpect(status().isForbidden());
        verifyNoInteractions(timelines, enrollments, ownership);
    }

    @Test
    void enrollmentFailureNeverReturnsAZeroSeries() throws Exception {
        when(enrollments.requireEnrolled(course, student))
                .thenThrow(new ApiException(HttpStatus.FORBIDDEN, "student.not-enrolled", course));
        mvc.perform(as(student, "STUDENT")).andExpect(status().isForbidden());
        verifyNoInteractions(timelines);
    }

    @Test
    void ownershipDependencyFailureIsNotConvertedToAccessOrNoData() throws Exception {
        UUID teacher = UUID.randomUUID();
        when(ownership.isOwner(teacher, course)).thenThrow(new ApiException(
                HttpStatus.SERVICE_UNAVAILABLE, "courses.ownership-unavailable"));
        mvc.perform(as(teacher, "PROFESSOR")).andExpect(status().isServiceUnavailable());
        verifyNoInteractions(timelines, enrollments);
    }

    @Test
    void rejectsUnsupportedGranularityAndInvalidDate() throws Exception {
        mvc.perform(as(student, "STUDENT").param("granularity", "day")).andExpect(status().isBadRequest());
        mvc.perform(as(student, "STUDENT").with(request -> {
            request.setParameter("to", "not-a-date");
            return request;
        })).andExpect(status().isBadRequest());
        verifyNoInteractions(timelines);
    }

    @Test
    void defaultsDatesUsingTheApplicationClockInTheStudentZone() throws Exception {
        when(clock.withZone(org.mockito.ArgumentMatchers.any())).thenReturn(
                Clock.fixed(Instant.parse("2026-10-24T01:00:00Z"), ZoneOffset.ofHours(-3)));
        mvc.perform(get(path()).header("X-Principal-Type", "user").header("X-Organization-Id", TestOrganization.ID.toString()).header("X-User-Id", student.toString())
                .header("X-User-Roles", "STUDENT")).andExpect(status().isOk());
        verify(timelines).timelineOf(course, student, to.minusWeeks(12), to);
    }

    private MockHttpServletRequestBuilder as(UUID actor, String roles) {
        return request().header("X-Principal-Type", "user").header("X-Organization-Id", TestOrganization.ID.toString()).header("X-User-Id", actor.toString())
                .header("X-User-Roles", roles);
    }

    private MockHttpServletRequestBuilder request() {
        return get(path()).param("from", from.toString()).param("to", to.toString());
    }

    private String path() {
        return "/api/roadmap/courses/" + course + "/students/" + student + "/xp-timeline";
    }
}
