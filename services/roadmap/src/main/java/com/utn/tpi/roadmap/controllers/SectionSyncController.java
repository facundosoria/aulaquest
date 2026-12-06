package com.utn.tpi.roadmap.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.SyncJobDtos.SyncJobView;
import com.utn.tpi.roadmap.security.PlatformAccess;
import com.utn.tpi.roadmap.services.CourseOrganizationGuard;
import com.utn.tpi.roadmap.services.RoadmapSyncJobService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Sincronización de las unidades del roadmap con las secciones de Courses
 * (HU-36, T-37.2). El POST encola el trabajo y responde 202; el GET devuelve
 * su estado. Solo PROFESSOR dueño de la cohorte o ADMIN/GESTOR. El endpoint
 * está siempre disponible: no depende de ninguna feature flag.
 */
@RestController
@RequestMapping("${app.api.private-path}")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "Roadmap unit sync")
@SuppressWarnings("PMD.CommentSize")
public class SectionSyncController {

    /** Staff or administrator access. */
    private final PlatformAccess access;

    /** Cola durable de sincronizaciones. */
    private final RoadmapSyncJobService syncJobs;

    /** Dueño de la cohorte (Courses/Tema 02). */
    private final CohortOwnershipClient ownership;

    /**
     * Encola la sincronización de las unidades con las secciones activas de
     * Courses. Devuelve 202 con el job; el cliente consulta su estado y, al
     * terminar, vuelve a leer el roadmap.
     *
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param professorId X-User-Id que puso el Gateway
     * @param idempotencyKey clave para repetir el pedido sin encolar dos veces
     * @param traceId trace id del Gateway, si vino
     * @return 202 con el job encolado o el que ya estaba activo
     */
    @PostMapping("/courses/{courseId}/sections/sync")
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    @Operation(summary = "Encolar la sincronización de unidades con Courses",
            description = "Reconcilia por la sección de Courses a la que está anclada cada unidad: "
                    + "crea la que falta, renombra si cambió el título y actualiza la posición. "
                    + "Responde 202 con el job; el estado se consulta en "
                    + "GET /courses/{courseId}/sections/sync/{jobId}. Idempotente.")
    @ApiResponses({
        @ApiResponse(responseCode = "202", description = "Job encolado (o ya activo)"),
        @ApiResponse(responseCode = "401", description = "Falta identidad autenticada", content = @Content),
        @ApiResponse(responseCode = "403", description = "No es ADMIN ni profesor dueño de la cohorte",
                content = @Content)
    })
    public ResponseEntity<SyncJobView> sync(@PathVariable("courseId") UUID courseCohortId,
                                            @AuthenticationPrincipal UUID professorId,
                                            @RequestHeader(value = "Idempotency-Key", required = false)
                                            String idempotencyKey,
                                            @RequestHeader(value = "X-Correlation-Id", required = false)
                                            String traceId) {
        requireOwner(courseCohortId, professorId);
        SyncJobView job = syncJobs.enqueue(courseCohortId, professorId, idempotencyKey, traceId);
        return ResponseEntity.accepted()
                .location(ServletUriComponentsBuilder.fromCurrentRequest()
                        .path("/{jobId}").buildAndExpand(job.id()).toUri())
                .body(job);
    }

    /**
     * Estado del job de sincronización.
     *
     * @param courseCohortId cohorte
     * @param jobId job devuelto por el POST
     * @param professorId usuario que consulta (dueño de la cohorte o manager)
     * @return estado y resumen del job
     */
    @GetMapping("/courses/{courseId}/sections/sync/{jobId}")
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    @Operation(summary = "Estado del job de sincronización de unidades")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Estado del job"),
        @ApiResponse(responseCode = "401", description = "Falta identidad autenticada", content = @Content),
        @ApiResponse(responseCode = "403", description = "No es ADMIN ni profesor dueño de la cohorte",
                content = @Content),
        @ApiResponse(responseCode = "404", description = "El job no existe o no es de esa cohorte",
                content = @Content)
    })
    public SyncJobView status(@PathVariable("courseId") UUID courseCohortId,
                              @PathVariable("jobId") UUID jobId,
                              @AuthenticationPrincipal UUID professorId) {
        // The job may have been enqueued by another teacher of the cohort: authorize by cohort.
        requireOwner(courseCohortId, professorId);
        return syncJobs.status(courseCohortId, jobId);
    }

    /**
     * Dueño de la cohorte o ADMIN (T-01.4): 403 al ajeno, 503 sin Courses.
     * @param courseCohortId cohorte
     * @param professorId profesor autenticado
     */
    private void requireOwner(UUID courseCohortId, UUID professorId) {
        CourseOrganizationGuard.requireVisible(ownership, courseCohortId);
        boolean admin = access.isCohortManager();
        if (!admin && !ownership.isOwner(professorId, courseCohortId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "course.not-owner", courseCohortId);
        }
    }
}
