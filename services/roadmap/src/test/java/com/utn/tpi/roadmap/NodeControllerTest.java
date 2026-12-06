package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.security.CohortOwnershipGuard;
import com.utn.tpi.roadmap.common.security.SecurityConfig;
import com.utn.tpi.roadmap.controllers.NodeController;
import com.utn.tpi.roadmap.dtos.NodeDetailDto;
import com.utn.tpi.roadmap.services.NodeDetailService;
import com.utn.tpi.roadmap.services.UnitMaterialService;
import com.utn.tpi.roadmap.services.RoadmapRef;
import com.utn.tpi.roadmap.services.RoadmapResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import com.utn.tpi.roadmap.security.LegacyRolePlatformAccess;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Instant;
import java.util.UUID;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU-05 (T-05.1, revisión Copilot): contrato web del detalle de nodo.
 * Slice MVC con el filtro real del Gateway: el alumno sale de
 * {@code X-User-Id}, nunca de la URL ni del body (T-01.7).
 */
@WebMvcTest(NodeController.class)
@Import({SecurityConfig.class, CohortOwnershipGuard.class, LegacyRolePlatformAccess.class})
@EnableWebSecurity
class NodeControllerTest {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    /** MVC con la cadena de seguridad real. */
    @Autowired
    private MockMvc mvc;

    /** Lógica de detalle, simulada. */
    @MockitoBean
    private NodeDetailService service;

    /** Material por unidad (HU-46), simulado: no se ejerce en este test. */
    @MockitoBean
    private UnitMaterialService unitMaterialService;

    /** Dueño de la cohorte, simulado. */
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

    @Test
    void professorWithStudentRoleStillRequiresOwnership() throws Exception {
        mvc.perform(detail(courseId, nodeId).with(actingAs("PROFESSOR,STUDENT", studentId)))
                .andExpect(status().isForbidden());

        verify(ownership).isOwner(studentId, courseId);
        verifyNoInteractions(service);
    }

    /** Nodo de la URL. */
    private final UUID nodeId = UUID.randomUUID();

    /** Alumno del header del Gateway. */
    private final UUID studentId = UUID.randomUUID();

    /**
     * El estudiante ve el detalle: los PathVariables se mapean y el
     * alumno que recibe el servicio es el del principal autenticado.
     */
    @Test
    void studentSeesUnlockedDetail() throws Exception {
        when(service.detail(primary, nodeId, studentId, false))
                .thenReturn(NodeDetailDto.unlocked(nodeId, "Material de lectura", "CONTENT", true, true));

        mvc.perform(detail(courseId, nodeId).with(actingAs(Roles.STUDENT, studentId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(nodeId.toString()))
                .andExpect(jsonPath("$.data.title").value("Material de lectura"))
                .andExpect(jsonPath("$.data.type").value("CONTENT"))
                .andExpect(jsonPath("$.data.mandatory").value(true))
                .andExpect(jsonPath("$.data.read_by_me").value(true))
                .andExpect(jsonPath("$.data.status").value("UNLOCKED"));

        verify(service).detail(primary, nodeId, studentId, false);
    }

    /**
     * El material de Courses viaja en snake_case, con la URL firmada y sin los
     * nombres camelCase (HU-42).
     */
    @Test
    void unlockedDetailExposesMaterialWithSnakeCaseWireNames() throws Exception {
        UUID contentId = UUID.randomUUID();
        NodeDetailDto.Material material = new NodeDetailDto.Material(contentId, "Guía", "FILE",
                "PUBLISHED", "https://cdn/x", Instant.parse("2026-12-31T23:59:59Z"));
        when(service.detail(primary, nodeId, studentId, false)).thenReturn(
                NodeDetailDto.unlocked(nodeId, "Material de lectura", "CONTENT", true, true, material));

        mvc.perform(detail(courseId, nodeId).with(actingAs(Roles.STUDENT, studentId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.material.content_id").value(contentId.toString()))
                .andExpect(jsonPath("$.data.material.access_url").value("https://cdn/x"))
                .andExpect(jsonPath("$.data.material.access_url_expires_at").value("2026-12-31T23:59:59Z"))
                .andExpect(jsonPath("$.data.material.contentId").doesNotExist());
    }

    /**
     * El detalle bloqueado viaja sin los campos ocultos.
     */
    @Test
    void lockedDetailOmitsHiddenFields() throws Exception {
        when(service.detail(primary, nodeId, studentId, false)).thenReturn(NodeDetailDto.locked(nodeId));

        mvc.perform(detail(courseId, nodeId).with(actingAs(Roles.STUDENT, studentId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(nodeId.toString()))
                .andExpect(jsonPath("$.data.status").value("LOCKED"))
                .andExpect(jsonPath("$.data.title").doesNotExist())
                .andExpect(jsonPath("$.data.type").doesNotExist())
                .andExpect(jsonPath("$.data.mandatory").doesNotExist())
                .andExpect(jsonPath("$.data.read_by_me").doesNotExist());
    }

    /**
     * El profesor revisa el detalle del nodo como staff: ve el desafío, sin matrícula (#202).
     */
    @Test
    void professorSeesDetailAsStaff() throws Exception {
        UUID professorId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(service.detail(primary, nodeId, professorId, true)).thenReturn(NodeDetailDto.unlocked(
                nodeId, "Desafío teórico", "THEORETICAL_CHALLENGE", true, false, null, challengeId));

        mvc.perform(detail(courseId, nodeId).with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.type").value("THEORETICAL_CHALLENGE"))
                .andExpect(jsonPath("$.data.challenge_id").value(challengeId.toString()));

        verify(ownership).isOwner(professorId, courseId);
        verify(service).detail(primary, nodeId, professorId, true);
    }

    /**
     * El profesor de otra cohorte no ve el nodo ni su material: 403 (#202).
     */
    @Test
    void foreignProfessorCannotSeeDetail() throws Exception {
        UUID professorId = UUID.randomUUID();
        when(ownership.isOwner(professorId, courseId)).thenReturn(false);

        mvc.perform(detail(courseId, nodeId).with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isForbidden());

        verifyNoInteractions(service);
    }

    /**
     * El gestor revisa el detalle del nodo como staff (#202).
     */
    @Test
    void gestorSeesDetailAsStaff() throws Exception {
        UUID gestorId = UUID.randomUUID();
        when(service.detail(primary, nodeId, gestorId, true))
                .thenReturn(NodeDetailDto.unlocked(nodeId, "Material de lectura", "CONTENT", true, false));

        mvc.perform(detail(courseId, nodeId).with(actingAs(Roles.GESTOR, gestorId)))
                .andExpect(status().isOk());

        verify(ownership, never()).isOwner(gestorId, courseId);
        verify(service).detail(primary, nodeId, gestorId, true);
    }

    /**
     * El admin también puede ver el detalle del nodo, como staff.
     */
    @Test
    void adminSeesDetail() throws Exception {
        UUID adminId = UUID.randomUUID();
        when(service.detail(primary, nodeId, adminId, true))
                .thenReturn(NodeDetailDto.unlocked(nodeId, "Material de lectura", "CONTENT", true, true));

        mvc.perform(detail(courseId, nodeId).with(actingAs(Roles.ADMIN, adminId)))
                .andExpect(status().isOk());

        verify(ownership, never()).isOwner(adminId, courseId);
        verify(service).detail(primary, nodeId, adminId, true);
    }

    /**
     * Sin los headers del Gateway no hay identidad: 401.
     */
    @Test
    void anonymousIsUnauthorized() throws Exception {
        mvc.perform(detail(courseId, nodeId)).andExpect(status().isUnauthorized());
    }

    /**
     * Arma el GET de detalle.
     * @param course cohorte de la URL
     * @param node nodo de la URL
     * @return el request sin autenticar
     */
    private static MockHttpServletRequestBuilder detail(UUID course, UUID node) {
        return get(API + "/courses/" + course + "/nodes/" + node);
    }

    /**
     * Headers que inyecta el Gateway.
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
