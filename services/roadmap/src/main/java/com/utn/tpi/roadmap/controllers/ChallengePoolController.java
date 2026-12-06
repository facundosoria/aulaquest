package com.utn.tpi.roadmap.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.courses.CourseCohortsClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallenge;
import com.utn.tpi.roadmap.security.PlatformAccess;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.ChallengePoolDtos.ChallengePoolItem;
import com.utn.tpi.roadmap.dtos.ChallengePoolType;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Pool de desafíos publicados del Motor para asignar a un roadmap (HU-47).
 * Solo el PROFESSOR dueño de la cohorte, ADMIN o GESTOR; el ownership del
 * profesor se valida M2M contra Courses. ADMIN ve todos los publicados del
 * tipo. PROFESSOR y GESTOR ven los de cualquier autor cuya cohorte esté entre
 * sus cohortes asignadas, más los propios sin cohorte (F-05); con un Motor que
 * no expone {@code course_cohort_id} vuelven a ver solo los propios.
 */
@RestController
@RequestMapping("${app.api.private-path}")
@RequiredArgsConstructor
@Tag(name = "Challenge pool")
@SuppressWarnings("PMD.CommentSize")
public class ChallengePoolController {

    /** Staff or administrator access. */
    private final PlatformAccess access;

    /** Catálogo de desafíos del Motor. */
    private final MotorCatalogClient motorCatalog;

    /** Dueño de la cohorte (Courses, M2M). */
    private final CohortOwnershipClient ownership;

    /** Cohortes activas asignadas al docente (Courses, M2M, F-05). */
    private final CourseCohortsClient courseCohorts;

    /**
     * Desafíos publicados que el profesor puede asignar en la cohorte, del tipo pedido.
     * 403 si no es ADMIN ni dueño de la cohorte; 503 si el Motor no responde.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param type tipo de desafío pedido
     * @param professorId X-User-Id que puso el Gateway
     * @return los desafíos candidatos, en el orden del Motor
     */
    @GetMapping("/courses/{courseId}/challenge-pool")
    @RequirePermission(value = "roadmap.challenge-pool.read", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    @Operation(summary = "Listar el pool de desafíos publicados del profesor",
            description = "Desafíos PUBLISHED del Motor del tipo pedido. ADMIN ve los de cualquier autor. "
                    + "PROFESSOR y GESTOR ven los de cualquier autor de sus cohortes asignadas y los propios "
                    + "sin cohorte; si el Motor no expone course_cohort_id, solo los propios. "
                    + "503 si el Motor o Courses no responden.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Pool de desafíos del profesor"),
        @ApiResponse(responseCode = "400", description = "Tipo de desafío inválido", content = @Content),
        @ApiResponse(responseCode = "401", description = "Falta identidad autenticada", content = @Content),
        @ApiResponse(responseCode = "403", description = "No es ADMIN ni profesor dueño de la cohorte",
                content = @Content),
        @ApiResponse(responseCode = "503", description = "El Motor o Courses no responden",
                content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                        schema = @Schema(implementation = ProblemDetail.class)))
    })
    public List<ChallengePoolItem> challengePool(
            @PathVariable("courseId") UUID courseCohortId,
            @RequestParam("type") ChallengePoolType type,
            @AuthenticationPrincipal UUID professorId) {
        requireOwner(courseCohortId, professorId);
        boolean admin = isAdmin();
        // ADMIN ve todo; el docente y el GESTOR ven los desafíos de toda cohorte donde Courses les dio
        // una asignación activa, para poder copiar a esta uno de otra cohorte donde también enseñan.
        Set<UUID> assignedCohorts = admin ? Set.of() : courseCohorts.activeCohortIds(professorId);
        return motorCatalog.fetchPublishedChallenges().stream()
                .filter(challenge -> challenge.nodeType() == type.nodeType())
                .filter(challenge -> admin || visibleToTeacher(challenge, professorId, assignedCohorts))
                .map(challenge -> toItem(challenge, type,
                        admin || professorId.equals(challenge.authorId())))
                .toList();
    }

    /**
     * Un docente ve los desafíos de las cohortes que tiene asignadas y los propios sin cohorte. Con un Motor que no expone
     * {@code course_cohort_id}, el ítem se comporta como antes: solo el autor lo ve.
     * @param challenge desafío publicado
     * @param professorId docente autenticado
     * @param assignedCohorts cohortes con asignación activa del docente; vacío para ADMIN
     * @return true si el desafío entra en el pool del docente
     */
    private static boolean visibleToTeacher(MotorChallenge challenge, UUID professorId,
                                            Set<UUID> assignedCohorts) {
        if (challenge.courseCohortId() == null) {
            return professorId.equals(challenge.authorId());
        }
        return assignedCohorts.contains(challenge.courseCohortId());
    }

    /**
     * Traduce el desafío del Motor al DTO de wire.
     * @param challenge desafío publicado
     * @param type tipo pedido (ya coincide con el del desafío)
     * @param canEditContent true si el actor puede editar el contenido del desafío
     * @return el ítem de respuesta en snake_case
     */
    private static ChallengePoolItem toItem(MotorChallenge challenge, ChallengePoolType type,
                                            boolean canEditContent) {
        return new ChallengePoolItem(challenge.id(), type.name(), challenge.title(),
                challenge.difficulty(), challenge.authorId(), challenge.courseCohortId(),
                canEditContent);
    }

    /**
     * ADMIN, o dueño/asignado a la cohorte; el GESTOR pasa por la asignación (T-01.4): 403 al ajeno, 503 sin Courses.
     * @param courseCohortId cohorte
     * @param professorId profesor autenticado
     */
    private void requireOwner(UUID courseCohortId, UUID professorId) {
        com.utn.tpi.roadmap.services.CourseOrganizationGuard.requireVisible(ownership, courseCohortId);
        if (!isAdmin() && !ownership.isOwner(professorId, courseCohortId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "course.not-owner", courseCohortId);
        }
    }

    /**
     * Solo ADMIN es global para el contenido: GESTOR necesita asignación docente (F-05).
     * @return true si el principal tiene el permiso de administrador de cohortes
     */
    private boolean isAdmin() {
        return access.isCohortAdmin();
    }
}
