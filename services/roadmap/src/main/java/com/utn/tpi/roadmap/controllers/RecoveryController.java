package com.utn.tpi.roadmap.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.RecoveryDtos.CandidateRequest;
import com.utn.tpi.roadmap.dtos.RecoveryDtos.FailureRequest;
import com.utn.tpi.roadmap.dtos.RecoveryDtos.JobView;
import com.utn.tpi.roadmap.dtos.RecoveryDtos.PoolView;
import com.utn.tpi.roadmap.dtos.RecoveryDtos.PublishRequest;
import com.utn.tpi.roadmap.dtos.RecoveryDtos.ReconcileView;
import com.utn.tpi.roadmap.dtos.RecoveryDtos.RegenerateRequest;
import com.utn.tpi.roadmap.dtos.RecoveryDtos.SaveDraftRequest;
import com.utn.tpi.roadmap.security.PlatformAccess;
import com.utn.tpi.roadmap.services.CourseOrganizationGuard;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.recovery.RecoveryGenerationJobService;
import com.utn.tpi.roadmap.services.recovery.RecoveryProvisioningService;
import com.utn.tpi.roadmap.services.recovery.RecoveryStreamService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.UUID;

/**
 * Recuperación automática de vida: jobs, revisión, publicación y SSE.
 * Solo staff del curso con permiso de edición del grafo.
 */
@RestController
@RequestMapping("${app.api.private-path}")
@RequiredArgsConstructor
@Tag(name = "Recovery")
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public class RecoveryController {

    /** Staff o administrador. */
    private final PlatformAccess access;

    /** Dueño de la cohorte (Courses/Tema 02). */
    private final CohortOwnershipClient ownership;

    /** Cohorte de una sección. */
    private final GraphService graphService;

    /** Estados y acciones del job. */
    private final RecoveryGenerationJobService jobs;

    /** Pool y publicación. */
    private final RecoveryProvisioningService provisioning;

    /** SSE por curso. */
    private final RecoveryStreamService stream;

    /**
     * Jobs de recuperación de la cohorte.
     * @param courseCohortId cohorte
     * @param professorId docente autenticado
     * @return jobs del más nuevo al más viejo
     */
    @GetMapping("/courses/{courseId}/recovery-jobs")
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    @Operation(summary = "Jobs de recuperación de la cohorte")
    public List<JobView> list(@PathVariable("courseId") UUID courseCohortId,
                              @AuthenticationPrincipal UUID professorId) {
        requireOwner(courseCohortId, professorId);
        return jobs.list(courseCohortId);
    }

    /**
     * Crea la recuperación que falta en las secciones del curso con un desafío publicado.
     * @param courseCohortId cohorte
     * @param professorId docente autenticado
     * @return cantidades creadas y secciones salteadas
     */
    @PostMapping("/courses/{courseId}/recovery/reconcile")
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    @Operation(summary = "Reconciliar la recuperación del curso",
            description = "Idempotente. Por cada sección sin nodo de recuperación ni job activo y con un desafío "
                    + "teórico o práctico publicado, crea el nodo (curso sin IA) o el job (con IA). Devuelve "
                    + "created, jobs y skipped[{section_id, reason}] con reason has-recovery, recovery-deleted "
                    + "(el docente borró su nodo y no se repone), no-published-challenge, section-hidden o "
                    + "courses-unavailable (política de IA ilegible).")
    @ApiResponse(responseCode = "200", description = "Reconciliación hecha; puede no haber creado nada")
    @ApiResponse(responseCode = "403", description = "Sin permiso o no es dueño del curso")
    @ApiResponse(responseCode = "409", description = "course.archived: el roadmap está archivado")
    public ReconcileView reconcile(@PathVariable("courseId") UUID courseCohortId,
                                   @AuthenticationPrincipal UUID professorId) {
        requireOwner(courseCohortId, professorId);
        return provisioning.reconcile(courseCohortId);
    }

    /**
     * Drawer de recuperación de una sección.
     * @param sectionId sección
     * @param professorId docente autenticado
     * @return nodo, jobs, candidatos y rotación
     */
    @GetMapping("/sections/{sectionId}/recovery-pool")
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    @Operation(summary = "Pool de recuperación de una sección")
    public PoolView pool(@PathVariable UUID sectionId, @AuthenticationPrincipal UUID professorId) {
        requireOwner(graphService.cohortOfSection(sectionId), professorId);
        return provisioning.pool(sectionId);
    }

    /**
     * "Nuevo desafío" del drawer: crea un job manual teórico.
     * @param sectionId sección
     * @param professorId docente autenticado
     * @return 202 con el job
     */
    @PostMapping("/sections/{sectionId}/recovery-jobs")
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    @Operation(summary = "Crear una recuperación manual para la sección")
    public ResponseEntity<JobView> manual(@PathVariable UUID sectionId,
                                          @AuthenticationPrincipal UUID professorId) {
        requireOwner(graphService.cohortOfSection(sectionId), professorId);
        return ResponseEntity.accepted().body(jobs.manual(sectionId, professorId));
    }

    /**
     * El front empezó a generar la propuesta.
     * @param jobId job
     * @param professorId docente autenticado
     * @return el job actualizado
     */
    @PostMapping("/recovery-jobs/{jobId}/generation-started")
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    @Operation(summary = "Marcar el inicio de la generación con IA")
    public JobView generationStarted(@PathVariable UUID jobId, @AuthenticationPrincipal UUID professorId) {
        requireJobOwner(jobId, professorId);
        return jobs.generationStarted(jobId);
    }

    /**
     * El front terminó una propuesta y la deja para revisión.
     * @param jobId job
     * @param request desafío generado
     * @param professorId docente autenticado
     * @return el job actualizado
     */
    @PostMapping("/recovery-jobs/{jobId}/candidate")
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    @Operation(summary = "Registrar la propuesta generada")
    public JobView candidate(@PathVariable UUID jobId, @RequestBody CandidateRequest request,
                             @AuthenticationPrincipal UUID professorId) {
        requireJobOwner(jobId, professorId);
        return jobs.candidateReady(jobId, request);
    }

    /**
     * Guarda la propuesta actual como borrador.
     * @param jobId job
     * @param request desafío actual, opcional
     * @param professorId docente autenticado
     * @return el job actualizado
     */
    @PostMapping("/recovery-jobs/{jobId}/save-draft")
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    @Operation(summary = "Guardar la propuesta como borrador")
    public JobView saveDraft(@PathVariable UUID jobId,
                             @RequestBody(required = false) SaveDraftRequest request,
                             @AuthenticationPrincipal UUID professorId) {
        requireJobOwner(jobId, professorId);
        return jobs.saveDraft(jobId, request);
    }

    /**
     * Regenera la propuesta.
     * @param jobId job
     * @param request modo y si conserva la actual
     * @param professorId docente autenticado
     * @return el job en cola para generar
     */
    @PostMapping("/recovery-jobs/{jobId}/regenerate")
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    @Operation(summary = "Regenerar la propuesta, guardando o descartando la actual")
    public JobView regenerate(@PathVariable UUID jobId, @RequestBody(required = false) RegenerateRequest request,
                              @AuthenticationPrincipal UUID professorId) {
        requireJobOwner(jobId, professorId);
        return jobs.regenerate(jobId, request);
    }

    /**
     * Omite la recuperación por ahora.
     * @param jobId job
     * @param professorId docente autenticado
     * @return el job actualizado
     */
    @PostMapping("/recovery-jobs/{jobId}/defer")
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    @Operation(summary = "Omitir la recuperación por ahora")
    public JobView defer(@PathVariable UUID jobId, @AuthenticationPrincipal UUID professorId) {
        requireJobOwner(jobId, professorId);
        return jobs.defer(jobId);
    }

    /**
     * Retoma una recuperación omitida, fallida o agotada.
     * @param jobId job
     * @param professorId docente autenticado
     * @return el job actualizado
     */
    @PostMapping("/recovery-jobs/{jobId}/resume")
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    @Operation(summary = "Reanudar la recuperación")
    public JobView resume(@PathVariable UUID jobId, @AuthenticationPrincipal UUID professorId) {
        requireJobOwner(jobId, professorId);
        return jobs.resume(jobId);
    }

    /**
     * El front agotó sus reintentos de generación.
     * @param jobId job
     * @param request error reportado, opcional
     * @param professorId docente autenticado
     * @return el job actualizado
     */
    @PostMapping("/recovery-jobs/{jobId}/failure")
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    @Operation(summary = "Reportar un fallo de generación")
    public JobView failure(@PathVariable UUID jobId, @RequestBody(required = false) FailureRequest request,
                           @AuthenticationPrincipal UUID professorId) {
        requireJobOwner(jobId, professorId);
        return jobs.generationFailed(jobId, request);
    }

    /**
     * Publica el desafío y crea o amplía la recuperación.
     * @param jobId job
     * @param request desafío publicado
     * @param professorId docente autenticado
     * @return el job actualizado
     */
    @PostMapping("/recovery-jobs/{jobId}/publish")
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    @Operation(summary = "Publicar y crear o ampliar la recuperación")
    public JobView publish(@PathVariable UUID jobId, @RequestBody(required = false) PublishRequest request,
                           @AuthenticationPrincipal UUID professorId) {
        requireJobOwner(jobId, professorId);
        UUID challengeId = request == null ? null : request.challengeId();
        return jobs.publish(jobId, challengeId, request == null ? null : request.title(), professorId);
    }

    /**
     * Cancela la recuperación.
     * @param jobId job
     * @param professorId docente autenticado
     * @return el job cancelado
     */
    @PostMapping("/recovery-jobs/{jobId}/cancel")
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    @Operation(summary = "Cancelar la recuperación")
    public JobView cancel(@PathVariable UUID jobId, @AuthenticationPrincipal UUID professorId) {
        requireJobOwner(jobId, professorId);
        return jobs.cancel(jobId);
    }

    /**
     * SSE de la recuperación de la cohorte.
     * @param courseCohortId cohorte
     * @param professorId docente autenticado
     * @return el stream
     */
    @GetMapping(value = "/courses/{courseId}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    @Operation(summary = "Eventos de recuperación y progreso del curso")
    public SseEmitter events(@PathVariable("courseId") UUID courseCohortId,
                             @AuthenticationPrincipal UUID professorId) {
        requireOwner(courseCohortId, professorId);
        return stream.subscribe(courseCohortId);
    }

    /**
     * Dueño de la cohorte o staff de plataforma.
     * @param courseCohortId cohorte
     * @param professorId docente autenticado
     */
    private void requireOwner(UUID courseCohortId, UUID professorId) {
        CourseOrganizationGuard.requireVisible(ownership, courseCohortId);
        if (!access.isCohortManager() && !ownership.isOwner(professorId, courseCohortId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "course.not-owner", courseCohortId);
        }
    }

    /**
     * Autoriza por la cohorte del job.
     * @param jobId job
     * @param professorId docente autenticado
     */
    private void requireJobOwner(UUID jobId, UUID professorId) {
        requireOwner(jobs.cohortOf(jobId), professorId);
    }
}
