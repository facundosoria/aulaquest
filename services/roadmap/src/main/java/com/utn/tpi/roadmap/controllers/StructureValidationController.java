package com.utn.tpi.roadmap.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.security.PlatformAccess;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.StructureValidationDtos.StructureValidation;
import com.utn.tpi.roadmap.services.RoadmapRef;
import com.utn.tpi.roadmap.services.RoadmapResolver;
import com.utn.tpi.roadmap.services.RoadmapStructureValidator;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Validación del roadmap antes de guardarlo (HU-64, T-64.2). Mismo permiso
 * que el editor: ADMIN, GESTOR o el profesor dueño del curso.
 */
@RestController
@RequestMapping("${app.api.private-path}")
@RequiredArgsConstructor
@Tag(name = "Roadmap validation")
public class StructureValidationController {

    /** Qué devuelve la validación. */
    private static final String DOC = "Lista los problemas de la estructura: un nodo que exige "
            + "algo que ya nadie puede completar (node_without_path) y el roadmap sin ningún nodo de "
            + "recuperación iniciable (missing_recovery), también en un roadmap vacío. valid es true sólo si "
            + "no hay ninguno, así que missing_recovery también lo deja en false; es un aviso: ninguna "
            + "operación usa valid para bloquear el guardado. El invariante se evalúa por roadmap (un nodo "
            + "RECOVERY iniciable en cualquier unidad), no por unidad. Una unidad sin inicio o sin fin "
            + "es válida: el profesor puede borrarlos.";

    /** Staff or administrator access. */
    private final PlatformAccess access;

    /** Validación de la estructura. */
    private final RoadmapStructureValidator validator;

    /** Roadmap de la ruta, con el curso contra el que se autoriza. */
    private final RoadmapResolver roadmaps;

    /** Dueño de la cohorte (Courses/Tema 02). */
    private final CohortOwnershipClient ownership;

    /**
     * Problemas del roadmap principal del curso.
     *
     * @param courseCohortId cohorte del curso
     * @param professorId X-User-Id que puso el Gateway
     * @return la validación
     */
    @GetMapping("/courses/{courseId}/validation")
    @RequirePermission(value = "roadmap.graph-tools.read", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    @Operation(summary = "Validar el roadmap del curso", description = DOC)
    public StructureValidation ofCourse(@PathVariable("courseId") UUID courseCohortId,
                                        @AuthenticationPrincipal UUID professorId) {
        com.utn.tpi.roadmap.services.CourseOrganizationGuard.requireVisible(ownership, courseCohortId);
        return validated(roadmaps.ofCourse(courseCohortId), professorId);
    }

    /**
     * Problemas de un roadmap del curso por id (T-17.2).
     *
     * @param roadmapId roadmap
     * @param professorId X-User-Id que puso el Gateway
     * @return la validación
     */
    @GetMapping("/roadmaps/{roadmapId}/validation")
    @RequirePermission(value = "roadmap.graph-tools.read", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    @Operation(summary = "Validar un roadmap", description = DOC + " 404 si el roadmap no existe.")
    public StructureValidation ofRoadmap(@PathVariable UUID roadmapId, @AuthenticationPrincipal UUID professorId) {
        return validated(roadmaps.ofRoadmap(roadmapId), professorId);
    }

    private StructureValidation validated(RoadmapRef ref, UUID professorId) {
        boolean staff = access.isPlatformStaff();
        if (!staff && !ownership.isOwner(professorId, ref.courseCohortId())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "course.not-owner", ref.courseCohortId());
        }
        return validator.validate(ref);
    }
}
