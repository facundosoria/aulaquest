package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.security.CohortOwnershipGuard;
import com.utn.tpi.roadmap.common.security.SecurityConfig;
import com.utn.tpi.roadmap.controllers.ProgressController;
import com.utn.tpi.roadmap.dtos.ProgressDtos.ContentRead;
import com.utn.tpi.roadmap.dtos.ProgressDtos.CohortProgressPage;
import com.utn.tpi.roadmap.dtos.ProgressDtos.NodeProgressView;
import com.utn.tpi.roadmap.dtos.ProgressDtos.StudentProgress;
import com.utn.tpi.roadmap.models.NodeStatus;
import com.utn.tpi.roadmap.services.NodeProgressService;
import com.utn.tpi.roadmap.services.ProgressService;
import com.utn.tpi.roadmap.services.RoadmapAuthorizationService;
import com.utn.tpi.roadmap.services.SectionReadingProgressService;
import com.utn.tpi.roadmap.services.groups.GroupSelection;
import com.utn.tpi.roadmap.services.groups.GroupSelectionService;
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
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.security.access.AccessDeniedException;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU-15/HU-06: contrato web del progreso del estudiante.
 * Slice MVC con el filtro real del Gateway: el alumno sale de
 * {@code X-User-Id} y solo ve su propio progreso (RF-USR-07/08).
 */
@WebMvcTest(ProgressController.class)
@Import({SecurityConfig.class, CohortOwnershipGuard.class, LegacyRolePlatformAccess.class})
@EnableWebSecurity
class ProgressControllerTest {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    /** MVC con la cadena de seguridad real. */
    @Autowired
    private MockMvc mvc;

    /** Lógica de progreso, simulada. */
    @MockitoBean
    private ProgressService progressService;

    /** Permission checks for staff-only student reads. */
    @MockitoBean
    private RoadmapAuthorizationService authorization;

    /** Progreso general, simulado. */
    @MockitoBean
    private NodeProgressService nodeProgressService;

    /** Avance de lectura por sección, simulado. */
    @MockitoBean
    private SectionReadingProgressService readingProgressService;

    /** Comisión del alumno, simulada; sin configurar responde vacío (flag apagado). */
    @MockitoBean
    private GroupSelectionService groupSelection;

    /** Ownership de la cohorte, para el progreso agregado. */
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

    /** Alumno del header del Gateway. */
    private final UUID studentId = UUID.randomUUID();

    /** Profesor del header del Gateway. */
    private final UUID professorId = UUID.randomUUID();

    /** Nodo del desafío. */
    private final UUID nodeId = UUID.randomUUID();

    /**
     * La lectura queda registrada con su instante (HU-06, CA2).
     */
    @Test
    void studentMarksContentAsRead() throws Exception {
        Instant readAt = Instant.parse("2026-09-26T18:00:00Z");
        when(progressService.markAsRead(nodeId, studentId))
                .thenReturn(new ContentRead(studentId, nodeId, readAt, List.of()));

        mvc.perform(post(API + "/nodes/" + nodeId + "/read")
                        .with(actingAs(Roles.STUDENT, studentId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.node_id").value(nodeId.toString()))
                .andExpect(jsonPath("$.data.read_at").value("2026-09-26T18:00:00Z"));

        verify(progressService).markAsRead(nodeId, studentId);
    }

    /**
     * El estudiante ve su propio progreso general, sin las unidades ocultas
     * (T-36.3): sin comisión elegida no hay filtro de comisión.
     */
    @Test
    void studentSeesOwnProgress() throws Exception {
        RoadmapRef commissionRoadmap = RoadmapRef.primaryOf(courseId, UUID.randomUUID());
        when(roadmaps.ofCourse(courseId)).thenReturn(commissionRoadmap);
        when(nodeProgressService.progressForStudentView(commissionRoadmap, studentId, null))
                .thenReturn(studentProgress());

        mvc.perform(get(API + "/courses/" + courseId + "/students/" + studentId + "/progress")
                        .with(actingAs(Roles.STUDENT, studentId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.xp_total").value(250))
                .andExpect(jsonPath("$.data.current_lives").value(3))
                // El saldo no descuenta la reserva; free_lives es lo que puede poner en juego.
                .andExpect(jsonPath("$.data.reserved_lives").value(0))
                .andExpect(jsonPath("$.data.free_lives").value(3));

        verify(nodeProgressService).progressForStudentView(commissionRoadmap, studentId, null);
        verify(nodeProgressService, never()).progressFor(primary, studentId);
    }

    /**
     * El estudiante no ve el progreso ajeno: 403.
     */
    @Test
    void studentCannotSeeAnotherStudentsProgress() throws Exception {
        doThrow(new AccessDeniedException("denied")).when(authorization).requireStudentsProgressRead();

        mvc.perform(get(API + "/courses/" + courseId + "/students/" + UUID.randomUUID() + "/progress")
                        .with(actingAs(Roles.STUDENT, studentId)))
                .andExpect(status().isForbidden());
    }

    /**
     * El ADMIN ve el progreso de cualquier alumno.
     */
    @Test
    void adminSeesAnyProgress() throws Exception {
        when(nodeProgressService.progressFor(primary, studentId)).thenReturn(studentProgress());

        mvc.perform(get(API + "/courses/" + courseId + "/students/" + studentId + "/progress")
                        .with(actingAs(Roles.ADMIN, UUID.randomUUID())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.xp_total").value(250));

        verify(nodeProgressService).progressFor(primary, studentId);
    }

    /**
     * HU-44 (T-44.2): el alumno que consulta lo suyo recibe el avance limitado
     * a las unidades de la comisión elegida.
     */
    @Test
    void studentSeesOwnProgressFilteredByTheSelectedGroup() throws Exception {
        UUID groupId = UUID.randomUUID();
        Set<UUID> visibleSections = Set.of(UUID.randomUUID());
        when(groupSelection.selectionFor(primary, studentId, groupId))
                .thenReturn(Optional.of(new GroupSelection(List.of(), groupId, visibleSections)));
        when(nodeProgressService.progressForStudentView(primary, studentId, visibleSections))
                .thenReturn(studentProgress());

        mvc.perform(get(API + "/courses/" + courseId + "/students/" + studentId + "/progress")
                        .param("group_id", groupId.toString())
                        .with(actingAs(Roles.STUDENT, studentId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.xp_total").value(250));

        verify(nodeProgressService).progressForStudentView(primary, studentId, visibleSections);
        verify(nodeProgressService, never()).progressFor(primary, studentId);
    }

    /**
     * El profesor dueño de la cohorte ve el progreso de cualquier alumno.
     */
    @Test
    void ownerProfessorSeesAnyProgress() throws Exception {
        UUID professorId = UUID.randomUUID();
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(nodeProgressService.progressFor(primary, studentId)).thenReturn(studentProgress());

        mvc.perform(get(API + "/courses/" + courseId + "/students/" + studentId + "/progress")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.xp_total").value(250));

        verify(ownership).isOwner(professorId, courseId);
        verify(nodeProgressService).progressFor(primary, studentId);
    }

    /**
     * El profesor de otra cohorte no ve el progreso ajeno: 403.
     */
    @Test
    void foreignProfessorCannotSeeAnotherCoursesProgress() throws Exception {
        UUID professorId = UUID.randomUUID();
        when(ownership.isOwner(professorId, courseId)).thenReturn(false);

        mvc.perform(get(API + "/courses/" + courseId + "/students/" + studentId + "/progress")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isForbidden());

        verifyNoInteractions(nodeProgressService);
    }

    /**
     * HU-44 (T-44.2): el staff ve el avance completo del alumno, aunque mande
     * {@code group_id}; no pasa por la selección de comisión.
     */
    @Test
    void staffSeesTheFullProgressEvenWithGroupId() throws Exception {
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(nodeProgressService.progressFor(primary, studentId)).thenReturn(studentProgress());

        mvc.perform(get(API + "/courses/" + courseId + "/students/" + studentId + "/progress")
                        .param("group_id", UUID.randomUUID().toString())
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isOk());

        verify(nodeProgressService).progressFor(primary, studentId);
        verifyNoInteractions(groupSelection);
    }

    /**
     * T-22.1, hallazgo 2: un profesor ajeno al curso no ve el progreso de su
     * alumno (antes no había chequeo de dueño en este endpoint).
     */
    @Test
    void foreignProfessorCannotSeeProgress() throws Exception {
        when(ownership.isOwner(professorId, courseId)).thenReturn(false);

        mvc.perform(get(API + "/courses/" + courseId + "/students/" + studentId + "/progress")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isForbidden());

        verify(nodeProgressService, never()).progressFor(any(), any());
    }

    /**
     * La ruta por roadmap autoriza contra su cohorte, no contra otra del profesor.
     */
    @Test
    void foreignProfessorCannotSeeProgressByRoadmap() throws Exception {
        UUID foreignCourseId = UUID.randomUUID();
        UUID roadmapId = UUID.randomUUID();
        RoadmapRef foreignRoadmap = new RoadmapRef(foreignCourseId, roadmapId, true);
        when(roadmaps.ofRoadmap(roadmapId)).thenReturn(foreignRoadmap);
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(ownership.isOwner(professorId, foreignCourseId)).thenReturn(false);

        mvc.perform(get(API + "/roadmaps/" + roadmapId + "/students/" + studentId + "/progress")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ROADMAP_COURSE_NOT_OWNER"));

        verify(ownership).isOwner(professorId, foreignCourseId);
        verifyNoInteractions(nodeProgressService, groupSelection);
    }

    /**
     * Progreso general simulado para los tests de vista.
     * @return el DTO
     */
    private StudentProgress studentProgress() {
        List<NodeProgressView> nodes = List.of(new NodeProgressView(nodeId, NodeStatus.COMPLETED, null));
        return new StudentProgress(
                studentId, courseId, primary.roadmapId(), 250L, 3, 0, 3, false, 0, 0, nodes);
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
