package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.security.CohortOwnershipGuard;
import com.utn.tpi.roadmap.common.security.SecurityConfig;
import com.utn.tpi.roadmap.controllers.ProgressController;
import com.utn.tpi.roadmap.dtos.ProgressDtos.CohortProgressPage;
import com.utn.tpi.roadmap.services.NodeProgressService;
import com.utn.tpi.roadmap.services.ProgressService;
import com.utn.tpi.roadmap.services.RoadmapAuthorizationService;
import com.utn.tpi.roadmap.services.SectionReadingProgressService;
import com.utn.tpi.roadmap.services.groups.GroupSelectionService;
import com.utn.tpi.roadmap.services.RoadmapRef;
import com.utn.tpi.roadmap.services.RoadmapResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import com.utn.tpi.roadmap.security.LegacyRolePlatformAccess;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Pageable;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Contrato #134: el progreso agregado de la cohorte solo lo lee un servicio con
 * el scope {@code roadmap.progress.read}, o un usuario ADMIN/PROFESSOR.
 * Slice MVC con la cadena de seguridad real.
 */
@WebMvcTest(ProgressController.class)
@Import({SecurityConfig.class, CohortOwnershipGuard.class, LegacyRolePlatformAccess.class})
@EnableWebSecurity
class CohortProgressControllerTest {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    /** MVC con la cadena de seguridad real. */
    @Autowired
    private MockMvc mvc;

    /** Progreso agregado, simulado. */
    @MockitoBean
    private NodeProgressService nodeProgressService;

    /** Dependencias del controller que no se usan acá. */
    @MockitoBean
    private ProgressService progressService;

    /** Permission checks for staff-only student reads. */
    @MockitoBean
    private RoadmapAuthorizationService authorization;

    /** Dependencias del controller que no se usan acá. */
    @MockitoBean
    private SectionReadingProgressService readingProgressService;

    /** Dependencias del controller que no se usan acá. */
    @MockitoBean
    private GroupSelectionService groupSelection;

    /** Ownership de la cohorte, validado para personas. */
    @MockitoBean
    private CohortOwnershipClient ownership;

    /** Cohorte de la URL. */
    private final UUID courseId = UUID.randomUUID();

    /** Ruta a roadmap, simulada (T-17.2). */
    @MockitoBean
    private RoadmapResolver roadmaps;

    /** Roadmap principal que resuelve la ruta por curso. */
    private final RoadmapRef primary = RoadmapRef.primaryOf(courseId, UUID.randomUUID());

    /**
     * La ruta por curso resuelve el roadmap principal.
     */
    @BeforeEach
    void primaryRoadmap() {
        when(roadmaps.ofCourse(courseId)).thenReturn(primary);
    }

    /**
     * Un servicio con el scope recibe la página de progreso.
     */
    @Test
    void serviceWithScopeSeesCohortProgress() throws Exception {
        when(nodeProgressService.cohortProgress(eq(primary), any(Pageable.class)))
                .thenReturn(new CohortProgressPage(List.of(), 0, 50, 0, 0));

        mvc.perform(cohortProgress().with(actingAsService("MS,roadmap.progress.read")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.page").value(0))
                .andExpect(jsonPath("$.data.size").value(50))
                .andExpect(jsonPath("$.data.total_elements").value(0));
    }

    /**
     * Un servicio con rol MS pero sin el scope recibe 403.
     */
    @Test
    void serviceWithoutScopeIsForbidden() throws Exception {
        mvc.perform(cohortProgress().with(actingAsService("MS,challenges.catalog.read")))
                .andExpect(status().isForbidden());
    }

    /**
     * Un profesor ve el progreso de la cohorte.
     */
    @Test
    void professorSeesCohortProgress() throws Exception {
        UUID professor = UUID.randomUUID();
        when(ownership.isOwner(professor, courseId)).thenReturn(true);
        when(nodeProgressService.cohortProgress(eq(primary), any(Pageable.class)))
                .thenReturn(new CohortProgressPage(List.of(), 0, 50, 0, 0));

        mvc.perform(cohortProgress().with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isOk());
    }

    /**
     * Un profesor ajeno a la cohorte recibe 403.
     */
    @Test
    void strangerProfessorIsForbidden() throws Exception {
        mvc.perform(cohortProgress().with(actingAs(Roles.COURSE_PROFESSOR, UUID.randomUUID())))
                .andExpect(status().isForbidden());
    }

    /**
     * Un alumno no ve el progreso de toda la cohorte.
     */
    @Test
    void studentIsForbidden() throws Exception {
        mvc.perform(cohortProgress().with(actingAs(Roles.STUDENT, UUID.randomUUID())))
                .andExpect(status().isForbidden());
    }

    /**
     * Sin identidad del Gateway: 401.
     */
    @Test
    void anonymousIsUnauthorized() throws Exception {
        mvc.perform(cohortProgress()).andExpect(status().isUnauthorized());
    }

    /**
     * Arma el GET del progreso agregado de la cohorte.
     * @return el request sin autenticar
     */
    private MockHttpServletRequestBuilder cohortProgress() {
        return get(API + "/courses/" + courseId + "/progress");
    }

    /**
     * Identidad técnica que el Gateway ya validó, con los scopes dados.
     * @param scopes valor de X-Service-Scopes
     * @return el procesador que agrega los headers de servicio
     */
    private static RequestPostProcessor actingAsService(String scopes) {
        return request -> {
            request.addHeader("X-Principal-Type", "service");
            request.addHeader("X-Organization-Id", com.utn.tpi.roadmap.support.TestOrganization.ID.toString());
            request.addHeader("X-Service-Id", "backoffice-service");
            request.addHeader("X-Service-Scopes", scopes);
            return request;
        };
    }

    /**
     * Headers que inyecta el Gateway para un usuario.
     * @param role rol en X-User-Roles
     * @param userId X-User-Id
     * @return el procesador que agrega los headers
     */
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
