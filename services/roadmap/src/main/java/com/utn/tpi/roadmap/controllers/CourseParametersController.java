package com.utn.tpi.roadmap.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.tpi.roadmap.security.CohortOwnershipGuard;
import com.utn.tpi.roadmap.dtos.EffectiveParametersDtos.EffectiveParameters;
import com.utn.tpi.roadmap.services.EffectiveCourseParameterService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Parámetros efectivos de la cohorte para el editor de nodos. */
@RestController
@RequestMapping("${app.api.private-path}")
@RequiredArgsConstructor
@Tag(name = "Course parameters")
public class CourseParametersController {

    /** Parámetros efectivos de la cohorte. */
    private final EffectiveCourseParameterService parameters;

    /** Dueño de la cohorte (Courses, M2M). */
    private final CohortOwnershipGuard cohortOwnership;

    /**
     * Parámetros efectivos de PAR-01, PAR-09, PAR-13 y PAR-20.
     * @param courseCohortId cohorte
     * @param authentication identidad del Gateway
     * @return valores efectivos para el editor
     */
    @GetMapping("/courses/{courseId}/effective-parameters")
    @RequirePermission(value = "roadmap.graph-tools.read", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    @Operation(summary = "Parámetros efectivos de la cohorte",
            description = "Devuelve dificultades de PAR-01 con su XP, la curva PAR-09, el tope PAR-13 "
                    + "y el tiempo PAR-20. Si Courses no responde, usa los globales de Backoffice "
                    + "para dificultades y curva. Si la curva PAR-09 no está disponible, la devuelve "
                    + "vacía; solo responde 503 si Backoffice no entrega ningún parámetro.")
    public EffectiveParameters effectiveParameters(@PathVariable("courseId") UUID courseCohortId,
                                                   Authentication authentication) {
        cohortOwnership.requireProfessorOwner(courseCohortId, authentication);
        return EffectiveParameters.from(parameters.forCourseLenient(courseCohortId));
    }
}
