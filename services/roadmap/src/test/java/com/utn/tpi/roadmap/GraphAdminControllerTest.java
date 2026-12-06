package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.common.security.SecurityConfig;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.controllers.GraphAdminController;
import com.utn.tpi.roadmap.dtos.GraphAdminDtos.GraphReport;
import com.utn.tpi.roadmap.dtos.GraphAdminDtos.RoadmapDifference;
import com.utn.tpi.roadmap.dtos.GraphAdminDtos.RoadmapFailure;
import com.utn.tpi.roadmap.graph.sync.GraphReconciliation;
import org.junit.jupiter.api.Nested;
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

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HT-18 (T-18.2): contrato web de la reconstrucción y la reconciliación de
 * Neo4j. Slice MVC con el filtro real del Gateway: sólo el ADMIN las corre.
 */
@WebMvcTest(GraphAdminController.class)
@Import(SecurityConfig.class)
@EnableWebSecurity
class GraphAdminControllerTest {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    /** MVC con la cadena de seguridad real. */
    @Autowired
    private MockMvc mvc;

    /** Reconstrucción y reconciliación, simuladas. */
    @MockitoBean
    private GraphReconciliation reconciliation;

    /** Roadmap que coincide. */
    private final UUID inSync = UUID.randomUUID();

    /** Roadmap con una diferencia. */
    private final UUID outOfSync = UUID.randomUUID();

    /** Roadmap dado de baja. */
    private final UUID removed = UUID.randomUUID();

    /** Roadmap que falló. */
    private final UUID failed = UUID.randomUUID();

    /** Reporte de una pasada. */
    private final GraphReport report = new GraphReport(2, 1,
            List.of(new RoadmapDifference(outOfSync, List.of("faltan nodos: x"))), List.of(removed),
            List.of(new RoadmapFailure(failed, "Neo4j no responde")), List.of(outOfSync));

    @Nested
    class Rebuild {

        @Test
        void theAdminGetsTheReportInSnakeCase() throws Exception {
            when(reconciliation.rebuildAll()).thenReturn(report);

            mvc.perform(post(API + "/admin/graph/rebuild").with(as(Roles.ADMIN)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.checked").value(2))
                    .andExpect(jsonPath("$.data.matching").value(1))
                    .andExpect(jsonPath("$.data.different[0].roadmap_id").value(outOfSync.toString()))
                    .andExpect(jsonPath("$.data.different[0].differences[0]").value("faltan nodos: x"))
                    .andExpect(jsonPath("$.data.removed_roadmaps[0]").value(removed.toString()))
                    .andExpect(jsonPath("$.data.failures[0].roadmap_id").value(failed.toString()))
                    .andExpect(jsonPath("$.data.failures[0].error").value("Neo4j no responde"))
                    .andExpect(jsonPath("$.data.marked_again[0]").value(outOfSync.toString()));
        }

        @Test
        void withNeo4jUnavailableIs503() throws Exception {
            when(reconciliation.rebuildAll())
                    .thenThrow(new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "graph.unavailable"));

            mvc.perform(post(API + "/admin/graph/rebuild").with(as(Roles.ADMIN)))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.code").value("ROADMAP_GRAPH_UNAVAILABLE"));
        }
    }

    @Nested
    class Reconcile {

        @Test
        void aPassAlreadyRunningIs409() throws Exception {
            when(reconciliation.reconcile())
                    .thenThrow(new ApiException(HttpStatus.CONFLICT, "graph.pass-running"));

            mvc.perform(post(API + "/admin/graph/reconcile").with(as(Roles.ADMIN)))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("ROADMAP_GRAPH_PASS_RUNNING"));
        }

        @Test
        void theAdminGetsTheReport() throws Exception {
            when(reconciliation.reconcile()).thenReturn(report);

            mvc.perform(post(API + "/admin/graph/reconcile").with(as(Roles.ADMIN)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.marked_again[0]").value(outOfSync.toString()));
        }
    }

    @Nested
    class Authorization {

        @Test
        void aProfessorIs403() throws Exception {
            mvc.perform(post(API + "/admin/graph/rebuild").with(as(Roles.COURSE_PROFESSOR)))
                    .andExpect(status().isForbidden());

            verifyNoInteractions(reconciliation);
        }

        @Test
        void aGestorIs403() throws Exception {
            mvc.perform(post(API + "/admin/graph/reconcile").with(as(Roles.GESTOR)))
                    .andExpect(status().isForbidden());

            verifyNoInteractions(reconciliation);
        }

        @Test
        void aStudentIs403() throws Exception {
            mvc.perform(post(API + "/admin/graph/rebuild").with(as(Roles.STUDENT)))
                    .andExpect(status().isForbidden());

            verifyNoInteractions(reconciliation);
        }

        @Test
        void withoutGatewayIdentityIs401() throws Exception {
            mvc.perform(post(API + "/admin/graph/rebuild"))
                    .andExpect(status().isUnauthorized());

            verifyNoInteractions(reconciliation);
        }
    }

    private static RequestPostProcessor as(String role) {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", UUID.randomUUID().toString());
            request.addHeader("X-User-Roles", role);
            return request;
        };
    }
}
