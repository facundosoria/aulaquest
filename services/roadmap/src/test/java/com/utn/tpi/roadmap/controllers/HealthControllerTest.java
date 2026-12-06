package com.utn.tpi.roadmap.controllers;

import com.utn.tpi.roadmap.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.authz.PermissionDeniedException;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.courses.CourseGroup;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.common.security.SecurityConfig;
import com.utn.tpi.roadmap.dtos.HealthDtos.Progress;
import com.utn.tpi.roadmap.dtos.HealthDtos.StudentHealth;
import com.utn.tpi.roadmap.dtos.HealthDtos.Xp;
import com.utn.tpi.roadmap.services.RoadmapAuthorizationService;
import com.utn.tpi.roadmap.services.RoadmapRef;
import com.utn.tpi.roadmap.services.RoadmapResolver;
import com.utn.tpi.roadmap.services.StudentHealthService;
import com.utn.tpi.roadmap.services.EnrollmentResolver;
import com.utn.tpi.roadmap.services.groups.GroupSelection;
import com.utn.tpi.roadmap.services.groups.GroupSelectionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import com.utn.tpi.roadmap.security.LegacyRolePlatformAccess;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(HealthController.class)
@Import({SecurityConfig.class, LegacyRolePlatformAccess.class})
@EnableWebSecurity
class HealthControllerTest {

    private static final String API = "/api/roadmap";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private StudentHealthService health;

    @MockitoBean
    private RoadmapResolver roadmaps;

    @MockitoBean
    private CohortOwnershipClient ownership;

    @MockitoBean
    private EnrollmentResolver enrollments;

    @MockitoBean
    private GroupSelectionService groupSelection;

    @MockitoBean
    private RoadmapAuthorizationService authorization;

    private final UUID courseId = UUID.randomUUID();
    private final UUID studentId = UUID.randomUUID();
    private final UUID professorId = UUID.randomUUID();
    private final UUID roadmapId = UUID.randomUUID();
    private final RoadmapRef primary = RoadmapRef.primaryOf(courseId, roadmapId);

    @BeforeEach
    void resolvePrimaryRoadmap() {
        when(ownership.isInOrganization(eq(courseId), any(UUID.class))).thenReturn(true);
        when(roadmaps.ofCourse(courseId)).thenReturn(primary);
    }

    @Test
    void studentCanReadOnlyTheirOwnHealthThroughMeRoute() throws Exception {
        Set<UUID> visibleSections = Set.of(UUID.randomUUID());
        when(groupSelection.selectionFor(primary, studentId, null))
                .thenReturn(Optional.of(new GroupSelection(List.of(), null, visibleSections)));
        when(health.healthFor(primary, studentId, visibleSections, true)).thenReturn(response());

        mvc.perform(get(API + "/courses/{courseId}/students/me/health", courseId)
                        .with(actingAsUser(Roles.STUDENT, studentId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.student_id").value(studentId.toString()))
                .andExpect(jsonPath("$.data.course_id").value(courseId.toString()))
                .andExpect(jsonPath("$.data.progress.progress_pct").value(30.0))
                .andExpect(jsonPath("$.data.xp.total").value(1250))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"lives\":null")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"streak\":null")));

        verify(health).healthFor(primary, studentId, visibleSections, true);
        verify(enrollments).requireEnrolled(courseId, studentId);
    }

    @Test
    void studentCanSelectAGroupForTheirOwnHealth() throws Exception {
        UUID requestedGroupId = UUID.randomUUID();
        UUID otherGroupId = UUID.randomUUID();
        Set<UUID> selectedSections = Set.of(UUID.randomUUID());
        when(groupSelection.selectionFor(primary, studentId, requestedGroupId))
                .thenReturn(Optional.of(new GroupSelection(
                        List.of(new CourseGroup(requestedGroupId, "2W1"),
                                new CourseGroup(otherGroupId, "2W2")),
                        requestedGroupId, selectedSections)));
        when(health.healthFor(primary, studentId, selectedSections, true)).thenReturn(response());

        mvc.perform(get(API + "/courses/{courseId}/students/me/health", courseId)
                        .param("group_id", requestedGroupId.toString())
                        .with(actingAsUser(Roles.STUDENT, studentId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.student_id").value(studentId.toString()));

        verify(groupSelection).selectionFor(primary, studentId, requestedGroupId);
        verify(health).healthFor(primary, studentId, selectedSections, true);
    }

    @Test
    void studentCannotUseIdRouteToReadAnotherStudentsHealth() throws Exception {
        mvc.perform(get(API + "/courses/{courseId}/students/{studentId}/health", courseId, studentId)
                        .with(actingAsUser(Roles.STUDENT, studentId)))
                .andExpect(status().isForbidden());

        verifyNoInteractions(health);
    }

    @Test
    void professorMustOwnCohortAndAdminDoesNotNeedOwnershipLookup() throws Exception {
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(health.healthFor(primary, studentId, null, false)).thenReturn(response());

        mvc.perform(get(API + "/courses/{courseId}/students/{studentId}/health", courseId, studentId)
                        .with(actingAsUser(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isOk());
        verify(health).healthFor(primary, studentId, null, false);

        UUID adminId = UUID.randomUUID();
        mvc.perform(get(API + "/courses/{courseId}/students/{studentId}/health", courseId, studentId)
                        .with(actingAsUser(Roles.ADMIN, adminId)))
                .andExpect(status().isOk());
        verify(ownership, never()).isOwner(adminId, courseId);
    }

    @Test
    void professorWithoutCohortOwnershipIsForbidden() throws Exception {
        when(ownership.isOwner(professorId, courseId)).thenReturn(false);

        mvc.perform(get(API + "/courses/{courseId}/students/{studentId}/health", courseId, studentId)
                        .with(actingAsUser(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isForbidden());

        verifyNoInteractions(health);
    }

    @Test
    void gestorWithoutCohortOwnershipIsForbidden() throws Exception {
        when(ownership.isOwner(professorId, courseId)).thenReturn(false);

        mvc.perform(get(API + "/courses/{courseId}/students/{studentId}/health", courseId, studentId)
                        .with(actingAsUser(Roles.GESTOR, professorId)))
                .andExpect(status().isForbidden());

        verifyNoInteractions(health);
    }

    @Test
    void callerWithoutTheProgressReadPermissionIsRejected() throws Exception {
        doThrow(new PermissionDeniedException()).when(authorization).requireStudentsProgressRead();

        mvc.perform(get(API + "/courses/{courseId}/students/{studentId}/health", courseId, studentId)
                        .with(actingAsUser(Roles.STUDENT, UUID.randomUUID())))
                .andExpect(status().isForbidden());

        verifyNoInteractions(health);
    }

    @Test
    void serviceNeedsDedicatedScope() throws Exception {
        mvc.perform(get(API + "/courses/{courseId}/students/{studentId}/health", courseId, studentId)
                        .with(actingAsService("other.scope")))
                .andExpect(status().isForbidden());

        when(health.healthFor(primary, studentId, null, false)).thenReturn(response());
        mvc.perform(get(API + "/courses/{courseId}/students/{studentId}/health", courseId, studentId)
                        .with(actingAsService("roadmap.health.read")))
                .andExpect(status().isOk());
        verify(health).healthFor(primary, studentId, null, false);
    }

    private StudentHealth response() {
        return new StudentHealth(studentId, courseId, roadmapId, new Progress(3, 10, 30.0),
                new Xp(1250, 4, 1000, 1500L, 250L, false), null, null,
                Instant.parse("2026-10-22T14:03:00Z"));
    }

    private static RequestPostProcessor actingAsService(String scopes) {
        return request -> {
            request.addHeader("X-Principal-Type", "service");
            request.addHeader("X-Organization-Id", com.utn.tpi.roadmap.support.TestOrganization.ID.toString());
            request.addHeader("X-Service-Id", "notifications-service");
            request.addHeader("X-Service-Scopes", scopes);
            return request;
        };
    }

    private static RequestPostProcessor actingAsUser(String role, UUID userId) {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-User-Id", userId.toString());
            request.addHeader("X-User-Roles", role);
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            return request;
        };
    }
}
