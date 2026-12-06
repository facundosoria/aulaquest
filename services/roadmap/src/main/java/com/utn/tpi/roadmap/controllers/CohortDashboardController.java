package com.utn.tpi.roadmap.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.security.PlatformAccess;
import com.utn.tpi.roadmap.common.time.StudentZone;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.CohortDashboardDtos.CohortSummaryView;
import com.utn.tpi.roadmap.dtos.CohortDashboardDtos.XpTimelineView;
import com.utn.tpi.roadmap.services.dashboard.CohortSummaryService;
import com.utn.tpi.roadmap.services.dashboard.SummaryPeriod;
import com.utn.tpi.roadmap.services.dashboard.XpTimelineService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Clock;
import java.time.LocalDate;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Endpoints de métricas agregadas de una cohorte. */
@RestController
@RequestMapping("${app.api.private-path}")
@RequiredArgsConstructor
@Tag(name = "Dashboard de cohorte")
@SuppressWarnings("PMD.CommentSize")
public class CohortDashboardController {
    /** Antigüedad por defecto de la serie en semanas. */
    private static final int DEFAULT_WEEKS = 12;
    /** Staff or administrator access. */
    private final PlatformAccess access;

    /** Servicio del resumen agregado. */
    private final CohortSummaryService summaries;
    /** Servicio de la serie de XP. */
    private final XpTimelineService timelines;
    /** Verifica titularidad del profesor en Courses. */
    private final CohortOwnershipClient ownership;
    /** Reloj para derivar la fecha local por defecto. */
    private final Clock clock;

    /** Devuelve el resumen agregado del curso o de una comisión, acumulado o de un período.
     * @param courseId cohorte consultada
     * @param groupId comisión opcional
     * @param from inicio inclusivo opcional del período
     * @param to fin inclusivo opcional; sin él, hoy
     * @param userId identidad autenticada
     * @return resumen agregado
     */
    @GetMapping("/courses/{courseId}/progress/summary")
    @RequirePermission(value = "roadmap.dashboard.read", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    @Operation(summary = "Resumen agregado de progreso de cohorte", description = "Activo en los últimos 7 días "
            + "significa movimiento de XP o actividad diaria (aprobación de nodo o lectura obligatoria). "
            + "Percentiles con nearest-rank. Las matrículas activas son la población; sin identidades. "
            + "Con from/to (fechas inclusivas en StudentZone.ID, máximo 53 semanas; sin to, hoy) xp.*, "
            + "by_node[].completed y nodes.by_status.completed cuentan sólo lo ocurrido en el rango.")
    @ApiResponses({@ApiResponse(responseCode = "200", description = "Resumen anónimo",
            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                    schema = @Schema(implementation = CohortSummaryView.class))),
            @ApiResponse(responseCode = "400", description = "Rango inválido", content = @Content),
            @ApiResponse(responseCode = "403", description = "Profesor no dueño", content = @Content),
            @ApiResponse(responseCode = "404", description = "Curso o comisión inexistente", content = @Content)})
    public CohortSummaryView summary(@PathVariable("courseId") UUID courseId,
            @RequestParam(name = "group_id", required = false) UUID groupId,
            @RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to,
            @AuthenticationPrincipal UUID userId) {
        authorize(courseId, userId);
        SummaryPeriod period = SummaryPeriod.of(from, to, LocalDate.now(clock.withZone(StudentZone.ID)));
        return summaries.summaryOf(courseId, groupId, period);
    }

    /** Consulta la serie semanal con inicio y fin inclusivos.
     * @param courseId cohorte
     * @param granularity granularidad week
     * @param from inicio
     * @param to fin
     * @param userId actor
     * @return serie agregada
     */
    @GetMapping("/courses/{courseId}/xp-timeline")
    @RequirePermission(value = "roadmap.dashboard.read", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    @Operation(summary = "Serie semanal de XP de cohorte", description = "Semanas ISO calculadas en la zona "
            + "StudentZone.ID; el rango es inclusivo. Activo por semana significa movimiento de XP o actividad diaria. "
            + "Con una muestra menor al mínimo configurado, xp_total y active_students son null por privacidad.")
    @ApiResponses({@ApiResponse(responseCode = "200", description = "Serie semanal",
            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                    schema = @Schema(implementation = XpTimelineView.class))),
            @ApiResponse(responseCode = "400", description = "Granularidad o rango inválido", content = @Content),
            @ApiResponse(responseCode = "403", description = "Profesor no dueño", content = @Content)})
    public XpTimelineView timeline(@PathVariable("courseId") UUID courseId,
            @RequestParam(defaultValue = "week") String granularity,
            @RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to,
            @AuthenticationPrincipal UUID userId) {
        authorize(courseId, userId);
        LocalDate end = to == null ? LocalDate.now(clock.withZone(StudentZone.ID)) : to;
        LocalDate start = from == null ? end.minusWeeks(DEFAULT_WEEKS) : from;
        if (!"week".equals(granularity)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "timeline.granularity-unsupported");
        }
        return timelines.timelineOf(courseId, start, end);
    }

    /** Autoriza al staff de plataforma o al docente dueño de la cohorte.
     * @param courseId cohorte consultada
     * @param userId identidad autenticada
     */
    private void authorize(UUID courseId, UUID userId) {
        // The route permission already limits callers to ADMIN, GESTOR and PROFESSOR.
        if (!access.isPlatformStaff() && !ownership.isOwner(userId, courseId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "course.not-owner", courseId);
        }
    }
}
