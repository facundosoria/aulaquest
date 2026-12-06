package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.common.security.SecurityConfig;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.controllers.RecoveryController;
import com.utn.tpi.roadmap.dtos.RecoveryDtos.ReconcileView;
import com.utn.tpi.roadmap.dtos.RecoveryDtos.SkippedSection;
import com.utn.tpi.roadmap.security.LegacyRolePlatformAccess;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.recovery.RecoveryGenerationJobService;
import com.utn.tpi.roadmap.services.recovery.RecoveryProvisioningService;
import com.utn.tpi.roadmap.services.recovery.RecoveryStreamService;
import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Contrato web de {@code POST /courses/{id}/recovery/reconcile}. */
@WebMvcTest(RecoveryController.class)
@Import({SecurityConfig.class, LegacyRolePlatformAccess.class})
@EnableWebSecurity
class RecoveryReconcileControllerTest {

    private static final String API = "/api/roadmap";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private RecoveryProvisioningService provisioning;

    @MockitoBean
    private CohortOwnershipClient ownership;

    @MockitoBean
    private GraphService graphService;

    @MockitoBean
    private RecoveryGenerationJobService jobs;

    @MockitoBean
    private RecoveryStreamService stream;

    private final UUID courseId = UUID.randomUUID();
    private final UUID professorId = UUID.randomUUID();
    private final UUID sectionId = UUID.randomUUID();

    @Test
    void ownerGetsCountsAndSkipReasons() throws Exception {
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(provisioning.reconcile(courseId)).thenReturn(new ReconcileView(1, 2,
                List.of(new SkippedSection(sectionId, "has-recovery"))));

        mvc.perform(post(API + "/courses/" + courseId + "/recovery/reconcile")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.created").value(1))
                .andExpect(jsonPath("$.data.jobs").value(2))
                .andExpect(jsonPath("$.data.skipped[0].section_id").value(sectionId.toString()))
                .andExpect(jsonPath("$.data.skipped[0].reason").value("has-recovery"));
    }

    @Test
    void secondCallCreatesNothing() throws Exception {
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(provisioning.reconcile(courseId))
                .thenReturn(new ReconcileView(1, 0, List.of()))
                .thenReturn(new ReconcileView(0, 0, List.of(new SkippedSection(sectionId, "has-recovery"))));

        for (int call = 0; call < 2; call++) {
            mvc.perform(post(API + "/courses/" + courseId + "/recovery/reconcile")
                    .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.created").value(1 - call));
        }
    }

    @Test
    void archivedCourseIs409() throws Exception {
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(provisioning.reconcile(courseId))
                .thenThrow(new ApiException(HttpStatus.CONFLICT, "course.archived", courseId));

        mvc.perform(post(API + "/courses/" + courseId + "/recovery/reconcile")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isConflict());
    }

    @Test
    void studentAndStrangerAreForbidden() throws Exception {
        when(ownership.isOwner(professorId, courseId)).thenReturn(false);

        mvc.perform(post(API + "/courses/" + courseId + "/recovery/reconcile")
                        .with(actingAs(Roles.STUDENT, professorId)))
                .andExpect(status().isForbidden());
        mvc.perform(post(API + "/courses/" + courseId + "/recovery/reconcile")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isForbidden());

        verify(provisioning, never()).reconcile(any());
    }

    private static RequestPostProcessor actingAs(String role, UUID userId) {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", userId.toString());
            request.addHeader("X-User-Roles", role);
            return request;
        };
    }
}
