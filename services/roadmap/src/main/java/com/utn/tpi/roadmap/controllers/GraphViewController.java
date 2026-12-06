package com.utn.tpi.roadmap.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.security.PlatformAccess;
import com.utn.tpi.roadmap.security.StudentViewer;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.GraphViewDtos.GraphView;
import com.utn.tpi.roadmap.graph.view.GraphViewService;
import com.utn.tpi.roadmap.services.RoadmapRef;
import com.utn.tpi.roadmap.services.RoadmapResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Grafo entero de un roadmap para dibujarlo (HT-18, T-18.5). La vista completa
 * es del editor, como /relations; el alumno recibe sólo lo que ve en su mapa.
 */
@RestController
@RequestMapping("${app.api.private-path}")
@RequiredArgsConstructor
@Tag(name = "Roadmap graph")
public class GraphViewController {

    /** OpenAPI text shared by both graph routes. */
    private static final String GRAPH_DOC = "Nodos con tipo y posición (x e y en null: el front los acomoda), "
            + "aristas de los cinco tipos con el formato de GET /roadmaps/{id}/relations y layout con las "
            + "unidades y los tipos ocultos. La vista completa es de ADMIN, GESTOR o el profesor dueño del curso "
            + "(403 course.not-owner); el alumno recibe sólo las unidades visibles de su comisión y las aristas "
            + "visibles de tipos no ocultos, sin la lista de tipos ocultos.";

    /** Staff or administrator access. */
    private final PlatformAccess access;

    /** Vista de grafo. */
    private final GraphViewService graphView;

    /** Ruta a roadmap: principal del curso o por id (T-17.2). */
    private final RoadmapResolver roadmaps;

    /** Dueño de la cohorte (Courses/Tema 02). */
    private final CohortOwnershipClient ownership;

    /**
     * Grafo de un roadmap por id.
     *
     * @param roadmapId roadmap
     * @param groupId comisión del alumno; opcional si tiene una sola
     * @param authentication identidad que dejó el filtro del Gateway
     * @return nodos, aristas y layout
     */
    @GetMapping("/roadmaps/{roadmapId}/graph")
    @RequirePermission(value = "roadmap.graph.read", legacyRoles = {"STUDENT", "ADMIN", "GESTOR", "PROFESSOR"})
    @Operation(summary = "Grafo de un roadmap", description = GRAPH_DOC + " 404 roadmap.not-found-by-id.")
    public GraphView graphOfRoadmap(@PathVariable UUID roadmapId,
                                    @RequestParam(name = "group_id", required = false) UUID groupId,
                                    Authentication authentication) {
        return viewFor(roadmaps.ofRoadmap(roadmapId), groupId, authentication);
    }

    /**
     * Grafo del roadmap principal del curso.
     *
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param groupId comisión del alumno; opcional si tiene una sola
     * @param authentication identidad que dejó el filtro del Gateway
     * @return nodos, aristas y layout
     */
    @GetMapping("/courses/{courseId}/graph")
    @RequirePermission(value = "roadmap.graph.read", legacyRoles = {"STUDENT", "ADMIN", "GESTOR", "PROFESSOR"})
    @Operation(summary = "Grafo del roadmap principal", description = GRAPH_DOC + " 404 roadmap.not-found.")
    public GraphView graphOfCourse(@PathVariable("courseId") UUID courseCohortId,
                                   @RequestParam(name = "group_id", required = false) UUID groupId,
                                   Authentication authentication) {
        com.utn.tpi.roadmap.services.CourseOrganizationGuard.requireVisible(ownership, courseCohortId);
        return viewFor(roadmaps.ofCourse(courseCohortId), groupId, authentication);
    }

    // La vista completa trae aristas invisibles y tipos ocultos, que fuera de
    // acá sólo salen por /relations: exige lo mismo que ese endpoint. El
    // roadmap se resuelve antes, así que uno inexistente da 404 y no 403.
    private GraphView viewFor(RoadmapRef ref, UUID groupId, Authentication authentication) {
        return StudentViewer.idOf(authentication, access)
                .map(studentId -> graphView.studentView(ref, studentId, groupId))
                .orElseGet(() -> {
                    requireEditor(ref.courseCohortId(), authentication);
                    return graphView.professorView(ref);
                });
    }

    // Igual que GraphController y TypedRelationController: el staff de
    // plataforma ve cualquier curso (DEC-009); el profesor, solo los suyos.
    private void requireEditor(UUID courseCohortId, Authentication authentication) {
        if (access.isPlatformStaff()) {
            return;
        }
        boolean owner = authentication.getPrincipal() instanceof UUID professorId
                && ownership.isOwner(professorId, courseCohortId);
        if (!owner) {
            throw new ApiException(HttpStatus.FORBIDDEN, "course.not-owner", courseCohortId);
        }
    }
}
