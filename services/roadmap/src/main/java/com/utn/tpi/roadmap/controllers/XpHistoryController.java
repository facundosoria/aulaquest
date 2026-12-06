package com.utn.tpi.roadmap.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;

import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.security.PlatformAccess;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.ProgressDtos.XpMovementView;
import com.utn.tpi.roadmap.services.RoadmapAuthorizationService;
import com.utn.tpi.roadmap.services.XpHistoryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Historial de XP paginado de un alumno en una cohorte (issue #349).
 * Disponible como endpoint de producto fuera del perfil dev.
 */
@RestController
@RequestMapping("${app.api.private-path}")
@RequiredArgsConstructor
@Tag(name = "Xp history")
@SuppressWarnings("PMD.CommentSize")
public class XpHistoryController {

    /** Tamaño de página por defecto (issue #349). */
    private static final int DEFAULT_PAGE_SIZE = 20;

    /** Tipo OpenAPI de page y size. */
    private static final String INTEGER = "integer";

    /** Query param del inicio inclusivo del período. */
    private static final String FROM = "from";

    /** Query param del fin exclusivo del período. */
    private static final String TO = "to";

    /** Tipo OpenAPI de from y to. */
    private static final String STRING = "string";

    /** Formato OpenAPI de from y to. */
    private static final String DATE_TIME = "date-time";

    /** Staff or administrator access. */
    private final PlatformAccess access;

    /** Lectura del historial de XP. */
    private final XpHistoryService xpHistory;

    /** Permission check used when a staff member reads another student's history. */
    private final RoadmapAuthorizationService authorization;

    /** Cohort ownership from Courses. */
    private final CohortOwnershipClient ownership;

    /**
     * Historial de XP del propio alumno autenticado en el curso.
     * @param courseCohortId cohorte (Courses; en la URL es {@code courseId})
     * @param studentId alumno autenticado
     * @param from inicio inclusivo del período sobre {@code recordedAt}, opcional
     * @param to fin exclusivo del período sobre {@code recordedAt}, opcional
     * @param pageable paginación y orden (default: 20 por página, recordedAt DESC + id DESC)
     * @return la página de movimientos
     */
    @GetMapping("/courses/{courseId}/students/me/xp-history")
    @RequirePermission(value = "roadmap.student-progress.read", legacyRoles = {"STUDENT"})
    @PreAuthorize(Roles.PERSONS_ONLY)
    @Operation(summary = "Historial de XP del alumno autenticado en el curso",
            description = "Devuelve el historial de movimientos de XP del propio alumno autenticado en la cohorte. "
                    + "Orden por defecto: recordedAt DESC con desempate por id DESC. "
                    + "Tamaño de página acotado a un máximo de 200 elementos. "
                    + "sort admite recordedAt, xp, resultRevision e id; otro campo da 400. "
                    + "from (inclusivo) y to (exclusivo) acotan el período sobre recordedAt; son opcionales, "
                    + "van en ISO-8601 con zona (codificá + como %2B en la URL) y from tiene que ser anterior a to "
                    + "(si no, 400; solo se admiten años 0001 a 9999). "
                    + "pagination.total_items y pagination.total_pages cuentan solo lo que cae en el período. "
                    + "No exige matrícula activa.")
    @Parameter(name = "page", in = ParameterIn.QUERY, description = "Zero-based page index (0..N)",
            schema = @Schema(type = INTEGER, defaultValue = "0", minimum = "0"))
    @Parameter(name = "size", in = ParameterIn.QUERY, description = "The size of the page to be returned",
            schema = @Schema(type = INTEGER, defaultValue = "20", minimum = "1", maximum = "200"))
    @Parameter(name = FROM, in = ParameterIn.QUERY, required = false,
            description = "Inicio inclusivo sobre recordedAt (ISO-8601 con zona; codificar + como %2B; años 0001..9999)",
            schema = @Schema(type = STRING, format = DATE_TIME))
    @Parameter(name = TO, in = ParameterIn.QUERY, required = false,
            description = "Fin exclusivo sobre recordedAt (ISO-8601 con zona; codificar + como %2B; años 0001..9999)",
            schema = @Schema(type = STRING, format = DATE_TIME))
    public Page<XpMovementView> myHistory(
            @Parameter(description = "Identificador de la cohorte del curso", required = true)
            @PathVariable("courseId") UUID courseCohortId,
            @Parameter(hidden = true) @AuthenticationPrincipal UUID studentId,
            @RequestParam(name = FROM, required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
            @RequestParam(name = TO, required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to,
            @ParameterObject
            @PageableDefault(size = DEFAULT_PAGE_SIZE, sort = {XpHistoryService.RECORDED_AT, XpHistoryService.ID},
                    direction = Sort.Direction.DESC)
            Pageable pageable) {
        return xpHistory.historyOf(courseCohortId, studentId, from, to, pageable);
    }

    /**
     * Historial de XP de un alumno en la cohorte, del más reciente al más antiguo.
     * @param courseCohortId cohorte (Courses; en la URL sigue siendo {@code courseId})
     * @param studentId alumno
     * @param viewerId usuario autenticado
     * @param from inicio inclusivo del período sobre {@code recordedAt}, opcional
     * @param to fin exclusivo del período sobre {@code recordedAt}, opcional
     * @param pageable paginación y orden (default: 20 por página, recordedAt DESC + id DESC)
     * @return la página de movimientos
     */
    @GetMapping("/courses/{courseId}/students/{studentId}/xp-history")
    @PreAuthorize(Roles.PERSONS_ONLY)
    @Operation(summary = "Historial de XP paginado de un alumno",
            description = "Historial de movimientos de XP de un alumno en la cohorte, del más reciente al más antiguo. "
                    + "Orden por defecto: recordedAt DESC con desempate por id DESC. "
                    + "Tamaño de página acotado a un máximo de 200 elementos. "
                    + "sort admite recordedAt, xp, resultRevision e id; otro campo da 400. "
                    + "from (inclusivo) y to (exclusivo) acotan el período sobre recordedAt; son opcionales, "
                    + "van en ISO-8601 con zona (codificá + como %2B en la URL) y from tiene que ser anterior a to "
                    + "(si no, 400; solo se admiten años 0001 a 9999). "
                    + "pagination.total_items y pagination.total_pages cuentan solo lo que cae en el período. "
                    + "No exige matrícula activa.")
    @Parameter(name = "page", in = ParameterIn.QUERY, description = "Zero-based page index (0..N)",
            schema = @Schema(type = INTEGER, defaultValue = "0", minimum = "0"))
    @Parameter(name = "size", in = ParameterIn.QUERY, description = "The size of the page to be returned",
            schema = @Schema(type = INTEGER, defaultValue = "20", minimum = "1", maximum = "200"))
    @Parameter(name = FROM, in = ParameterIn.QUERY, required = false,
            description = "Inicio inclusivo sobre recordedAt (ISO-8601 con zona; codificar + como %2B; años 0001..9999)",
            schema = @Schema(type = STRING, format = DATE_TIME))
    @Parameter(name = TO, in = ParameterIn.QUERY, required = false,
            description = "Fin exclusivo sobre recordedAt (ISO-8601 con zona; codificar + como %2B; años 0001..9999)",
            schema = @Schema(type = STRING, format = DATE_TIME))
    public Page<XpMovementView> history(
            @Parameter(description = "Identificador de la cohorte del curso", required = true)
            @PathVariable("courseId") UUID courseCohortId,
            @Parameter(description = "Identificador funcional del alumno", required = true)
            @PathVariable UUID studentId,
            @Parameter(hidden = true) @AuthenticationPrincipal UUID viewerId,
            @RequestParam(name = FROM, required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
            @RequestParam(name = TO, required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to,
            @ParameterObject
            @PageableDefault(size = DEFAULT_PAGE_SIZE, sort = {XpHistoryService.RECORDED_AT, XpHistoryService.ID},
                    direction = Sort.Direction.DESC)
            Pageable pageable) {
        if (studentId.equals(viewerId)) {
            authorization.requireStudentProgressRead();
        } else {
            authorization.requireDashboardRead();
            requireOwner(courseCohortId, viewerId);
        }
        return xpHistory.historyOf(courseCohortId, studentId, from, to, pageable);
    }

    /**
     * Valida pertenencia: ADMIN y GESTOR tienen acceso total a la plataforma;
     * el profesor debe ser dueño de la cohorte en Courses.
     * @param courseCohortId cohorte consultada
     * @param actorId usuario autenticado
     */
    private void requireOwner(UUID courseCohortId, UUID actorId) {
        if (!access.isPlatformStaff() && !ownership.isOwner(actorId, courseCohortId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "course.not-owner", courseCohortId);
        }
    }
}
