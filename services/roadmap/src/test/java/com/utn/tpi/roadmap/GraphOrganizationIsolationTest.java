package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.security.SecurityConfig;
import com.utn.tpi.roadmap.controllers.GraphController;
import com.utn.tpi.roadmap.services.EnrollmentResolver;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.NodeCreationIdempotencyService;
import com.utn.tpi.roadmap.services.NodeEditLogService;
import com.utn.tpi.roadmap.services.StudentNodeExceptionService;
import com.utn.tpi.roadmap.services.groups.GroupSelectionService;
import com.utn.tpi.roadmap.services.RoadmapResolver;
import com.utn.tpi.roadmap.security.LegacyRolePlatformAccess;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.UUID;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Cross-organization graph writes are hidden before any mutation. */
@WebMvcTest(GraphController.class)
@Import({SecurityConfig.class, LegacyRolePlatformAccess.class})
@EnableWebSecurity
class GraphOrganizationIsolationTest {

    /** Excepciones por alumno, simuladas en el slice del controlador. */
    @MockitoBean
    private StudentNodeExceptionService studentExceptions;

    @Autowired private MockMvc mvc;
    @MockitoBean private GraphService graphService;
    @MockitoBean private CohortOwnershipClient ownership;
    @MockitoBean private NodeEditLogService editLog;
    @MockitoBean private NodeCreationIdempotencyService nodeCreationIdempotency;
    @MockitoBean private GroupSelectionService groupSelection;
    @MockitoBean private EnrollmentResolver enrollmentResolver;
    @MockitoBean private RoadmapResolver roadmaps;

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"ADMIN", "GESTOR", "PROFESSOR"})
    void cannotPatchForeignNode(String role) throws Exception {
        UUID node = UUID.randomUUID();
        UUID cohort = UUID.randomUUID();
        when(graphService.cohortOfNode(node)).thenReturn(cohort);
        mvc.perform(patch("/api/roadmap/nodes/{id}", node).with(person(role))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ROADMAP_NOT_FOUND"));
        verify(graphService, never()).patchNode(any(), any(), any());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"ADMIN", "GESTOR", "PROFESSOR"})
    void cannotPatchForeignSection(String role) throws Exception {
        UUID section = UUID.randomUUID();
        UUID cohort = UUID.randomUUID();
        when(graphService.cohortOfSection(section)).thenReturn(cohort);
        mvc.perform(patch("/api/roadmap/sections/{id}", section).with(person(role))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ROADMAP_NOT_FOUND"));
        verify(graphService, never()).patchSection(any(), any());
    }

    private RequestPostProcessor person(String role) {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-User-Id", UUID.randomUUID().toString());
            request.addHeader("X-User-Roles", role);
            request.addHeader("X-Organization-Id", UUID.randomUUID().toString());
            return request;
        };
    }
}
