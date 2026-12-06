package com.utn.tpi.roadmap.controllers;

import com.utn.tpi.roadmap.services.CourseOrganizationGuard;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.security.PlatformAccess;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.RankingDtos.RankingView;
import com.utn.tpi.roadmap.services.RankingPageRequest;
import com.utn.tpi.roadmap.services.RankingService;
import com.utn.tpi.roadmap.services.StudentRankingDisclosure;
import com.utn.tpi.roadmap.services.RoadmapResolver;
import com.utn.tpi.roadmap.services.XpScope;
import com.utn.tpi.roadmap.services.XpScopeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Ranking de la cohorte (HU-24, T-24.1) o de un roadmap (T-17.3). La
 * respuesta cambia según el rol: el alumno recibe la vista configurada y el
 * profesor dueño, ADMIN o GESTOR la identificada.
 */
@Slf4j
@SuppressWarnings("PMD.CommentSize")
@RestController
@RequestMapping("${app.api.private-path}")
@RequiredArgsConstructor
@Tag(name = "Ranking")
public class RankingController {

    /** Contrato de paginación, compartido por los dos endpoints. */
    private static final String PAGING_DOC = "PAGINACIÓN (opcional): sin page, size, sort, q ni zone la respuesta "
            + "es la de siempre, con todas las filas. Con alguno, el profesor recibe solo la ventana de rows más "
            + "page, size, total_elements y total_pages (del conjunto filtrado por q y zone); total_enrolled, "
            + "cutoffs y course_average siguen siendo los de toda la cohorte o comisión, y position, percentile y "
            + "zone de cada fila son los del ranking completo. Solo con sort=pos,asc (o sin sort) y sin q ni "
            + "zone, cada fila lleva cut (p90/p10, la primera pasado el corte) y gap_before respecto de la fila "
            + "previa, que puede estar en la página anterior; con otro orden o filtro se omiten. q parte el "
            + "texto en palabras y exige todas en nombre, apellido o legajo (perfil de Users), sin distinguir "
            + "mayúsculas ni tildes. El alumno pagina list por puesto (page y size) en la vista completa. "
            + "La vista compacta siempre devuelve su fila y los puestos inmediatamente contiguos. "
            + "sort, q y zone no se aplican al alumno, aunque se validan.";

    /** Staff or administrator access. */
    private final PlatformAccess access;

    /** Armado del ranking y de la vista por rol. */
    private final RankingService rankingService;

    /** Proyección de campos que el profesor ocultó a los alumnos. */
    private final StudentRankingDisclosure disclosure;

    /** Dueño de la cohorte (Courses). */
    private final CohortOwnershipClient ownership;

    /** Ruta a roadmap por id (T-17.2). */
    private final RoadmapResolver roadmaps;

    /** Ámbito del XP del roadmap (T-17.3). */
    private final XpScopeService xpScopes;

    /**
     * Ranking de la cohorte para quien consulta.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param groupId comisión para filtrar o null para ver toda la cohorte
     * @param window página, tamaño, orden, búsqueda y zona (todos opcionales)
     * @param userId usuario autenticado
     * @return vista del alumno o de staff, según el rol
     */
    @GetMapping("/courses/{courseId}/ranking")
    @RequirePermission(value = "roadmap.ranking.read", legacyRoles = {"STUDENT", "ADMIN", "GESTOR", "PROFESSOR"})
    @Operation(summary = "Ranking de la cohorte, según el rol",
            description = "Para el alumno ordena por XP o NOTAS según la configuración del curso. "
                    + "Con group_id filtra por comisión y recalcula "
                    + "los puestos, percentiles y cortes P90/P10 entre los alumnos de esa comisión. "
                    + "StudentRankingView indica la visibilidad COMPACT o FULL y trae cortes sin identidad. "
                    + "El profesor dueño de la cohorte, ADMIN y GESTOR reciben StaffRankingView con todas las filas "
                    + "identificadas. Los cortes solo existen con 10 o más inscriptos. La respuesta incluye "
                    + "course_average y course_average_status agregan media y mediana sobre la misma población; "
                    + "con muestra insuficiente la comparación es null. Su percentil coincide con me.percentile. "
                    + "data_status (FRESH, DEGRADED si faltó Accounting, Backoffice o algún perfil de Users, "
                    + "o STALE de la caché de respaldo), generated_at, ranking_order y roadmap_id. "
                    + PAGING_DOC)
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Ranking en la vista del rol que consulta",
                content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                        schema = @Schema(implementation = RankingView.class))),
        @ApiResponse(responseCode = "400",
                description = "page, size, sort o zone inválidos (ranking.query-invalid)",
                content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                        schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(responseCode = "401", description = "Falta identidad autenticada", content = @Content),
        @ApiResponse(responseCode = "403",
                description = "Alumno sin matrícula activa, no perteneciente a la comisión pedida, o profesor no dueño",
                content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                        schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(responseCode = "404",
                description = "Comisión pedida inexistente en la cohorte (para staff)",
                content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                        schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(responseCode = "503",
                description = "Courses o Users no responden al validar dueño o comisiones, o la base no responde sin respaldo en caché",
                content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                        schema = @Schema(implementation = ProblemDetail.class)))
    })
    public RankingView ranking(@PathVariable("courseId") UUID courseCohortId,
                               @RequestParam(name = "group_id", required = false) UUID groupId,
                               @ParameterObject PagingParams window,
                               @AuthenticationPrincipal UUID userId) {
        return rankingOf(XpScope.ofCourse(courseCohortId), groupId, window.toRequest(), userId);
    }

    /**
     * Ranking de un roadmap (T-17.3) con los mismos controles de su curso.
     * @param roadmapId roadmap de la URL
     * @param groupId comisión para filtrar (T-45.8) o null para todo el roadmap
     * @param window página, tamaño, orden, búsqueda y zona (todos opcionales)
     * @param userId usuario autenticado
     * @return vista del alumno o del profesor, según el rol
     */
    @GetMapping("/roadmaps/{roadmapId}/ranking")
    @RequirePermission(value = "roadmap.ranking.read", legacyRoles = {"STUDENT", "ADMIN", "GESTOR", "PROFESSOR"})
    @Operation(summary = "Ranking de un roadmap, según el rol",
            description = "Igual que el ranking del curso, autorizado contra el curso del roadmap. Si el roadmap "
                    + "está en modo ROADMAP ordena por su XP propio (o por NOTAS según su ranking_order, T-45.11) "
                    + "y desempata con sus ejercicios; si no, es el ranking del curso, con el ajuste del principal. "
                    + "Insignias y vidas perdidas siguen siendo del curso. Con group_id "
                    + "filtra por comisión igual que el ranking del curso. " + PAGING_DOC)
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Ranking en la vista del rol que consulta",
                content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                        schema = @Schema(implementation = RankingView.class))),
        @ApiResponse(responseCode = "400",
                description = "page, size, sort o zone inválidos (ranking.query-invalid)",
                content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                        schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(responseCode = "401", description = "Falta identidad autenticada", content = @Content),
        @ApiResponse(responseCode = "403",
                description = "Alumno sin matrícula activa en el curso, o profesor que no es su dueño",
                content = @Content),
        @ApiResponse(responseCode = "404", description = "El roadmap no existe (roadmap.not-found-by-id)",
                content = @Content)
    })
    public RankingView rankingInRoadmap(@PathVariable UUID roadmapId,
                                        @RequestParam(name = "group_id", required = false) UUID groupId,
                                        @ParameterObject PagingParams window,
                                        @AuthenticationPrincipal UUID userId) {
        return rankingOf(xpScopes.scopeOf(roadmaps.ofRoadmap(roadmapId)), groupId, window.toRequest(), userId);
    }

    private RankingView rankingOf(XpScope scope, UUID groupId, RankingPageRequest page, UUID userId) {
        CourseOrganizationGuard.requireVisible(
                ownership, scope.courseCohortId());
        if (access.isPlatformStaff()) {
            return staffView(scope, groupId, page);
        }
        if (access.isStudentsProgressReader() || access.isGraphEditor()) {
            if (!ownership.isOwner(userId, scope.courseCohortId())) {
                log.info("Rechazo de ranking por no ser dueño de la cohorte: courseCohortId={}, userId={}",
                        scope.courseCohortId(), userId);
                throw new ApiException(HttpStatus.FORBIDDEN, "course.not-owner", scope.courseCohortId());
            }
            return staffView(scope, groupId, page);
        }
        var studentView = rankingService.configuredStudentView(scope, userId, groupId, page);
        return disclosure.disclose(studentView,
                rankingService.hiddenFieldsOf(scope.courseCohortId(), studentView.visibility()));
    }

    private RankingView staffView(XpScope scope, UUID groupId, RankingPageRequest page) {
        return page == null ? rankingService.staffViewIn(scope, groupId)
                : rankingService.staffViewIn(scope, groupId, page);
    }

    /**
     * Parámetros opcionales de paginación de la URL.
     * @param page página desde 0 (por defecto 0)
     * @param size filas por página, de 1 a 100 (por defecto 20)
     * @param sort campo[,asc|desc] (por defecto pos,asc)
     * @param q texto a buscar en nombre, apellido y legajo (solo profesor)
     * @param zone p90, p10 o none (solo profesor)
     */
    public record PagingParams(
            @Schema(description = "Página, desde 0. Pedir una página sin filas devuelve rows vacío", example = "0")
            Integer page,
            @Schema(description = "Filas por página, de 1 a 100 (por defecto 20)", example = "20") Integer size,
            @Schema(description = "campo[,asc|desc]. Campos: pos, name, file_number, level, xp, badges, mandatory, "
                    + "lost_lives, percentile, zone, avg_score. Sin sentido: asc, salvo level, xp, badges, mandatory "
                    + "y avg_score que son desc. Los nulos van al final y el empate se resuelve por puesto. "
                    + "Solo profesor (se valida siempre)", example = "xp,desc") String sort,
            @Schema(description = "Texto en nombres, apellidos o legajo (sin distinguir mayúsculas ni tildes). "
                    + "Todas las palabras deben aparecer. Solo profesor", example = "sosa") String q,
            @Schema(description = "Solo las filas de esa zona: p90, p10 o none. Solo profesor (se valida siempre)",
                    allowableValues = {"p90", "p10", "none"}) String zone) {

        RankingPageRequest toRequest() {
            return RankingPageRequest.of(page, size, sort, q, zone);
        }
    }

}
