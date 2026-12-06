package ar.edu.utn.frc.tup.p4.progress.controller;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.platform.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.progress.model.CourseGrade;
import ar.edu.utn.frc.tup.p4.progress.model.CourseGradeFilters;
import ar.edu.utn.frc.tup.p4.progress.service.CourseGradeQueries;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeBreakdownResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeMatrixResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeSummaryResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradesResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.StudentAttemptHistoryResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CourseGradeRule;
import ar.edu.utn.frc.tup.p4.shared.error.InvalidIdentityException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * HTTP adapters for the course grade views.
 *
 * <p>They answer the question "how is this commission doing" without the caller having to ask one
 * student and one challenge at a time: one read returns the roster, one returns a single student,
 * one returns every attempt behind a student's total, and one returns the whole matrix.
 *
 * <p>The engine does not know which challenges belong to a cohort: the roadmap that places them
 * lives in Roadmap. Until that arrives through its own contract, the caller may send the slice it
 * is rendering through {@code challenge_ids} (and {@code mandatory_challenge_ids} so the mandatory
 * counters are exact); without it the engine answers for the challenges attempted in the course.
 */
@RestController
@RequiredArgsConstructor
@Tag(name = "Calificaciones",
        description = "Consulta de notas totales de una comision y de su desglose por desafio")
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public class CourseGradeController {
    /** Longest student, challenge or mandatory-challenge list a request may carry. */
    private static final int MAX_SCOPE_IDS = 200;

    /** Course grade use cases. */
    private final CourseGradeQueries courseGradeQueries;

    /**
     * Reads the final grade of every student of a commission.
     *
     * @param courseId course cohort identifier
     * @param challengeIds optional challenges to consider, empty for the challenges attempted
     * @param mandatoryChallengeIds optional mandatory challenges, empty when the caller cannot report them
     * @param rule optional aggregation rule, null for the configured default
     * @param approvalThreshold optional course threshold, null for the configured default
     * @param roster optional students, or the page of the inferred roster
     * @param authentication identity propagated by the Gateway
     * @return the grades of the commission
     */
    @GetMapping("${app.api.private-path}/courses/{courseId}/grades")
    @RequirePermission(value = "engine-challenge.grade-roster.read", legacyRoles = {"PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(
            operationId = "getCourseGrades",
            summary = "Consultar las notas de una comision",
            description = "Devuelve la nota total de cada alumno de la comision con los contadores que la explican. "
                    + "El profesor o gestor debe estar asignado al curso; los administradores no lo requieren. "
                    + "student_ids y challenge_ids acotan la respuesta a lo que el llamador esta mostrando. "
                    + "Sin student_ids el roster se pagina con page y size; total_elements cuenta todos los "
                    + "alumnos para recorrer las paginas siguientes.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Notas obtenidas exitosamente",
                    content = @Content(schema = @Schema(implementation = CourseGradesResponse.class))),
            @ApiResponse(responseCode = "400", description = "Filtros fuera de rango", content = @Content),
            @ApiResponse(responseCode = "401", description = "Identidad ausente o invalida", content = @Content),
            @ApiResponse(responseCode = "403", description = "Acceso denegado o curso no asignado", content = @Content),
            @ApiResponse(responseCode = "503", description = "Cursos no disponible para validar la asignacion",
                    content = @Content)
    })
    public ResponseEntity<CourseGradesResponse> getCourseGrades(
            @Parameter(description = "Identificador unico del curso o cohorte")
            @PathVariable("courseId") UUID courseId,
            @Parameter(description = "Desafios a incluir, separados por coma")
            @RequestParam(value = "challenge_ids", required = false) @Size(max = MAX_SCOPE_IDS) List<UUID> challengeIds,
            @Parameter(description = "Desafios obligatorios de la comision, separados por coma")
            @RequestParam(value = "mandatory_challenge_ids", required = false)
            @Size(max = MAX_SCOPE_IDS) List<UUID> mandatoryChallengeIds,
            @Parameter(description = "Regla de agregacion; por defecto la configurada")
            @RequestParam(value = "rule", required = false) CourseGradeRule rule,
            @Parameter(description = "Nota minima de aprobacion del curso, de 0 a 100")
            @RequestParam(value = "approval_threshold", required = false)
            @Min(CourseGrade.MIN_THRESHOLD) @Max(CourseGrade.MAX_THRESHOLD) Integer approvalThreshold,
            @ParameterObject @Valid RosterPageParams roster,
            Authentication authentication) {
        return ResponseEntity.ok(courseGradeQueries.getCourseGrades(
                extractUserId(authentication), extractRoles(authentication), organizationOf(authentication), courseId,
                roster.filters(challengeIds, mandatoryChallengeIds, rule, approvalThreshold)));
    }

    /**
     * Reads the summarized grades, student outcomes and challenge metrics for a course cohort.
     *
     * @param courseId course cohort identifier
     * @param challengeIds optional challenges to consider, empty for the challenges attempted
     * @param mandatoryChallengeIds optional mandatory challenges, empty when the caller cannot report them
     * @param rule optional aggregation rule, null for the configured default
     * @param approvalThreshold optional course threshold, null for the configured default
     * @param scope optional students to answer for, or the enrolled count of the whole cohort
     * @param authentication identity propagated by the Gateway
     * @return the grade summary of the commission
     */
    @GetMapping("${app.api.private-path}/courses/{courseId}/grades/summary")
    @RequirePermission(value = "engine-challenge.grade-roster.read", legacyRoles = {"PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(
            operationId = "getCourseGradeSummary",
            summary = "Consultar el resumen de notas de una comision",
            description = "Devuelve los agregados del curso: metricas de estudiantes por estado, distribucion "
                    + "y estadisticas de nota final e indicadores por desafio. Reutiliza la misma regla y umbral de "
                    + "aprobacion que /grades. Las listas de desafios admiten hasta 200 elementos y student_ids hasta 2000, "
                    + "que se procesan en bloques. Con enrolled_count y sin student_ids, los inscriptos sin intentos "
                    + "cuentan como no iniciados y la cantidad de alumnos es la mayor entre ambos. Cada desafio "
                    + "informa cuantos alumnos aprobaron, desaprobaron y entregaron.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Resumen de notas obtenido exitosamente",
                    content = @Content(schema = @Schema(implementation = CourseGradeSummaryResponse.class))),
            @ApiResponse(responseCode = "400", description = "Filtros fuera de rango", content = @Content),
            @ApiResponse(responseCode = "401", description = "Identidad ausente o invalida", content = @Content),
            @ApiResponse(responseCode = "403", description = "Acceso denegado o curso no asignado", content = @Content),
            @ApiResponse(responseCode = "503", description = "Cursos no disponible para validar la asignacion",
                    content = @Content)
    })
    public ResponseEntity<CourseGradeSummaryResponse> getCourseGradeSummary(
            @Parameter(description = "Identificador unico del curso o cohorte")
            @PathVariable("courseId") UUID courseId,
            @Parameter(description = "Desafios a incluir, separados por coma")
            @RequestParam(value = "challenge_ids", required = false) @Size(max = MAX_SCOPE_IDS) List<UUID> challengeIds,
            @Parameter(description = "Desafios obligatorios de la comision, separados por coma")
            @RequestParam(value = "mandatory_challenge_ids", required = false)
            @Size(max = MAX_SCOPE_IDS) List<UUID> mandatoryChallengeIds,
            @Parameter(description = "Regla de agregacion; por defecto la configurada")
            @RequestParam(value = "rule", required = false) CourseGradeRule rule,
            @Parameter(description = "Nota minima de aprobacion del curso, de 0 a 100")
            @RequestParam(value = "approval_threshold", required = false)
            @Min(CourseGrade.MIN_THRESHOLD) @Max(CourseGrade.MAX_THRESHOLD) Integer approvalThreshold,
            @ParameterObject @Valid GradeSummaryScopeParams scope,
            Authentication authentication) {
        return ResponseEntity.ok(courseGradeQueries.getCourseGradeSummary(
                extractUserId(authentication), extractRoles(authentication), organizationOf(authentication), courseId,
                filters(scope.studentIds(), challengeIds, mandatoryChallengeIds, rule, approvalThreshold)
                        .withEnrolledCount(scope.enrolledCount())));
    }

    /**
     * Reads the students of a commission against every challenge in one response.
     *
     * @param courseId course cohort identifier
     * @param challengeIds optional challenges to consider, empty for the challenges attempted
     * @param mandatoryChallengeIds optional mandatory challenges, empty when the caller cannot report them
     * @param rule optional aggregation rule, null for the configured default
     * @param approvalThreshold optional course threshold, null for the configured default
     * @param roster optional students, or the page of the inferred roster
     * @param authentication identity propagated by the Gateway
     * @return the grade matrix of the commission
     */
    @GetMapping("${app.api.private-path}/courses/{courseId}/grades/matrix")
    @RequirePermission(value = "engine-challenge.grade-roster.read", legacyRoles = {"PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(
            operationId = "getCourseGradeMatrix",
            summary = "Consultar la matriz de notas de una comision",
            description = "Devuelve una sola respuesta con la grilla alumnos por desafios: las columnas del curso "
                    + "y una fila por alumno con la nota que cuenta en cada desafio. Reemplaza N alumnos por M "
                    + "desafios llamadas por una sola. Sin student_ids el roster se pagina con page y size; "
                    + "total_elements cuenta todos los alumnos.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Matriz obtenida exitosamente",
                    content = @Content(schema = @Schema(implementation = CourseGradeMatrixResponse.class))),
            @ApiResponse(responseCode = "400", description = "Filtros fuera de rango", content = @Content),
            @ApiResponse(responseCode = "401", description = "Identidad ausente o invalida", content = @Content),
            @ApiResponse(responseCode = "403", description = "Acceso denegado o curso no asignado", content = @Content),
            @ApiResponse(responseCode = "503", description = "Cursos no disponible para validar la asignacion",
                    content = @Content)
    })
    public ResponseEntity<CourseGradeMatrixResponse> getCourseGradeMatrix(
            @Parameter(description = "Identificador unico del curso o cohorte")
            @PathVariable("courseId") UUID courseId,
            @Parameter(description = "Desafios a incluir, separados por coma")
            @RequestParam(value = "challenge_ids", required = false) @Size(max = MAX_SCOPE_IDS) List<UUID> challengeIds,
            @Parameter(description = "Desafios obligatorios de la comision, separados por coma")
            @RequestParam(value = "mandatory_challenge_ids", required = false)
            @Size(max = MAX_SCOPE_IDS) List<UUID> mandatoryChallengeIds,
            @Parameter(description = "Regla de agregacion; por defecto la configurada")
            @RequestParam(value = "rule", required = false) CourseGradeRule rule,
            @Parameter(description = "Nota minima de aprobacion del curso, de 0 a 100")
            @RequestParam(value = "approval_threshold", required = false)
            @Min(CourseGrade.MIN_THRESHOLD) @Max(CourseGrade.MAX_THRESHOLD) Integer approvalThreshold,
            @ParameterObject @Valid RosterPageParams roster,
            Authentication authentication) {
        return ResponseEntity.ok(courseGradeQueries.getCourseGradeMatrix(
                extractUserId(authentication), extractRoles(authentication), organizationOf(authentication), courseId,
                roster.filters(challengeIds, mandatoryChallengeIds, rule, approvalThreshold)));
    }

    /**
     * Reads the final grade of one student of the commission.
     *
     * @param courseId course cohort identifier
     * @param studentId student the professor reviews
     * @param challengeIds optional challenges to consider, empty for the challenges attempted
     * @param mandatoryChallengeIds optional mandatory challenges, empty when the caller cannot report them
     * @param rule optional aggregation rule, null for the configured default
     * @param approvalThreshold optional course threshold, null for the configured default
     * @param authentication identity propagated by the Gateway
     * @return the student's final grade
     */
    @GetMapping("${app.api.private-path}/courses/{courseId}/students/{studentId}/grade")
    @RequirePermission(value = "engine-challenge.grade.read", legacyRoles = {"STUDENT", "PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(
            operationId = "getStudentGrade",
            summary = "Consultar la nota total de un alumno",
            description = "Devuelve la nota total del alumno pedido, con el mismo objeto que una fila de la "
                    + "comision. Un alumno solo puede consultarse a si mismo; el profesor o gestor debe estar "
                    + "asignado al curso.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Nota obtenida exitosamente",
                    content = @Content(schema = @Schema(implementation = CourseGradeResponse.class))),
            @ApiResponse(responseCode = "400", description = "Filtros fuera de rango", content = @Content),
            @ApiResponse(responseCode = "401", description = "Identidad ausente o invalida", content = @Content),
            @ApiResponse(responseCode = "403", description = "Acceso denegado o curso no asignado", content = @Content),
            @ApiResponse(responseCode = "503", description = "Cursos no disponible para validar la asignacion",
                    content = @Content)
    })
    public ResponseEntity<CourseGradeResponse> getStudentGrade(
            @Parameter(description = "Identificador unico del curso o cohorte")
            @PathVariable("courseId") UUID courseId,
            @Parameter(description = "Identificador del alumno consultado")
            @PathVariable("studentId") UUID studentId,
            @Parameter(description = "Desafios a incluir, separados por coma")
            @RequestParam(value = "challenge_ids", required = false) @Size(max = MAX_SCOPE_IDS) List<UUID> challengeIds,
            @Parameter(description = "Desafios obligatorios de la comision, separados por coma")
            @RequestParam(value = "mandatory_challenge_ids", required = false)
            @Size(max = MAX_SCOPE_IDS) List<UUID> mandatoryChallengeIds,
            @Parameter(description = "Regla de agregacion; por defecto la configurada")
            @RequestParam(value = "rule", required = false) CourseGradeRule rule,
            @Parameter(description = "Nota minima de aprobacion del curso, de 0 a 100")
            @RequestParam(value = "approval_threshold", required = false)
            @Min(CourseGrade.MIN_THRESHOLD) @Max(CourseGrade.MAX_THRESHOLD) Integer approvalThreshold,
            Authentication authentication) {
        return ResponseEntity.ok(courseGradeQueries.getStudentGrade(
                extractUserId(authentication), extractRoles(authentication), organizationOf(authentication), courseId, studentId,
                filters(null, challengeIds, mandatoryChallengeIds, rule, approvalThreshold)));
    }

    /**
     * Reads the final grade of the authenticated student.
     *
     * @param courseId course cohort identifier
     * @param challengeIds optional challenges to consider, empty for the challenges attempted
     * @param mandatoryChallengeIds optional mandatory challenges, empty when the caller cannot report them
     * @param rule optional aggregation rule, null for the configured default
     * @param approvalThreshold optional course threshold, null for the configured default
     * @param authentication identity propagated by the Gateway
     * @return the caller's final grade
     */
    @GetMapping("${app.api.private-path}/courses/{courseId}/students/me/grade")
    @RequirePermission(value = "engine-challenge.grade.read", legacyRoles = {"STUDENT", "PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(
            operationId = "getOwnGrade",
            summary = "Consultar mi nota total en un curso",
            description = "Devuelve la nota total del alumno autenticado. La identidad sale siempre del token, "
                    + "nunca de un parametro.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Nota obtenida exitosamente",
                    content = @Content(schema = @Schema(implementation = CourseGradeResponse.class))),
            @ApiResponse(responseCode = "400", description = "Filtros fuera de rango", content = @Content),
            @ApiResponse(responseCode = "401", description = "Identidad ausente o invalida", content = @Content),
            @ApiResponse(responseCode = "403", description = "Acceso denegado o curso no asignado", content = @Content)
    })
    public ResponseEntity<CourseGradeResponse> getOwnGrade(
            @Parameter(description = "Identificador unico del curso o cohorte")
            @PathVariable("courseId") UUID courseId,
            @Parameter(description = "Desafios a incluir, separados por coma")
            @RequestParam(value = "challenge_ids", required = false) @Size(max = MAX_SCOPE_IDS) List<UUID> challengeIds,
            @Parameter(description = "Desafios obligatorios de la comision, separados por coma")
            @RequestParam(value = "mandatory_challenge_ids", required = false)
            @Size(max = MAX_SCOPE_IDS) List<UUID> mandatoryChallengeIds,
            @Parameter(description = "Regla de agregacion; por defecto la configurada")
            @RequestParam(value = "rule", required = false) CourseGradeRule rule,
            @Parameter(description = "Nota minima de aprobacion del curso, de 0 a 100")
            @RequestParam(value = "approval_threshold", required = false)
            @Min(CourseGrade.MIN_THRESHOLD) @Max(CourseGrade.MAX_THRESHOLD) Integer approvalThreshold,
            Authentication authentication) {
        return ResponseEntity.ok(courseGradeQueries.getStudentGrade(
                extractUserId(authentication), extractRoles(authentication), organizationOf(authentication), courseId, null,
                filters(null, challengeIds, mandatoryChallengeIds, rule, approvalThreshold)));
    }

    /**
     * Reads the grade breakdown of one student of the commission.
     *
     * @param courseId course cohort identifier
     * @param studentId student the professor reviews
     * @param challengeIds optional challenges to consider, empty for the challenges attempted
     * @param mandatoryChallengeIds optional mandatory challenges, empty when the caller cannot report them
     * @param rule optional aggregation rule, null for the configured default
     * @param approvalThreshold optional course threshold, null for the configured default
     * @param authentication identity propagated by the Gateway
     * @return the breakdown behind the student's final grade
     */
    @GetMapping("${app.api.private-path}/courses/{courseId}/students/{studentId}/grade/breakdown")
    @RequirePermission(value = "engine-challenge.grade.read", legacyRoles = {"STUDENT", "PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(
            operationId = "getStudentGradeBreakdown",
            summary = "Consultar el desglose de la nota de un alumno",
            description = "Devuelve cada desafio que compone la nota total con la calificacion que cuenta, el "
                    + "intento que la define, la regla aplicada y el historial completo de intentos del alumno en "
                    + "ese desafio.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Desglose obtenido exitosamente",
                    content = @Content(schema = @Schema(implementation = CourseGradeBreakdownResponse.class))),
            @ApiResponse(responseCode = "400", description = "Filtros fuera de rango", content = @Content),
            @ApiResponse(responseCode = "401", description = "Identidad ausente o invalida", content = @Content),
            @ApiResponse(responseCode = "403", description = "Acceso denegado o curso no asignado", content = @Content),
            @ApiResponse(responseCode = "503", description = "Cursos no disponible para validar la asignacion",
                    content = @Content)
    })
    public ResponseEntity<CourseGradeBreakdownResponse> getStudentGradeBreakdown(
            @Parameter(description = "Identificador unico del curso o cohorte")
            @PathVariable("courseId") UUID courseId,
            @Parameter(description = "Identificador del alumno consultado")
            @PathVariable("studentId") UUID studentId,
            @Parameter(description = "Desafios a incluir, separados por coma")
            @RequestParam(value = "challenge_ids", required = false) @Size(max = MAX_SCOPE_IDS) List<UUID> challengeIds,
            @Parameter(description = "Desafios obligatorios de la comision, separados por coma")
            @RequestParam(value = "mandatory_challenge_ids", required = false)
            @Size(max = MAX_SCOPE_IDS) List<UUID> mandatoryChallengeIds,
            @Parameter(description = "Regla de agregacion; por defecto la configurada")
            @RequestParam(value = "rule", required = false) CourseGradeRule rule,
            @Parameter(description = "Nota minima de aprobacion del curso, de 0 a 100")
            @RequestParam(value = "approval_threshold", required = false)
            @Min(CourseGrade.MIN_THRESHOLD) @Max(CourseGrade.MAX_THRESHOLD) Integer approvalThreshold,
            Authentication authentication) {
        return ResponseEntity.ok(courseGradeQueries.getStudentGradeBreakdown(
                extractUserId(authentication), extractRoles(authentication), organizationOf(authentication), courseId, studentId,
                filters(null, challengeIds, mandatoryChallengeIds, rule, approvalThreshold)));
    }

    /**
     * Reads the grade breakdown of the authenticated student.
     *
     * @param courseId course cohort identifier
     * @param challengeIds optional challenges to consider, empty for the challenges attempted
     * @param mandatoryChallengeIds optional mandatory challenges, empty when the caller cannot report them
     * @param rule optional aggregation rule, null for the configured default
     * @param approvalThreshold optional course threshold, null for the configured default
     * @param authentication identity propagated by the Gateway
     * @return the breakdown behind the caller's final grade
     */
    @GetMapping("${app.api.private-path}/courses/{courseId}/students/me/grade/breakdown")
    @RequirePermission(value = "engine-challenge.grade.read", legacyRoles = {"STUDENT", "PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(
            operationId = "getOwnGradeBreakdown",
            summary = "Consultar el desglose de mi nota total",
            description = "Devuelve el desglose de la nota total del alumno autenticado. La identidad sale siempre "
                    + "del token, nunca de un parametro.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Desglose obtenido exitosamente",
                    content = @Content(schema = @Schema(implementation = CourseGradeBreakdownResponse.class))),
            @ApiResponse(responseCode = "400", description = "Filtros fuera de rango", content = @Content),
            @ApiResponse(responseCode = "401", description = "Identidad ausente o invalida", content = @Content),
            @ApiResponse(responseCode = "403", description = "Acceso denegado o curso no asignado", content = @Content)
    })
    public ResponseEntity<CourseGradeBreakdownResponse> getOwnGradeBreakdown(
            @Parameter(description = "Identificador unico del curso o cohorte")
            @PathVariable("courseId") UUID courseId,
            @Parameter(description = "Desafios a incluir, separados por coma")
            @RequestParam(value = "challenge_ids", required = false) @Size(max = MAX_SCOPE_IDS) List<UUID> challengeIds,
            @Parameter(description = "Desafios obligatorios de la comision, separados por coma")
            @RequestParam(value = "mandatory_challenge_ids", required = false)
            @Size(max = MAX_SCOPE_IDS) List<UUID> mandatoryChallengeIds,
            @Parameter(description = "Regla de agregacion; por defecto la configurada")
            @RequestParam(value = "rule", required = false) CourseGradeRule rule,
            @Parameter(description = "Nota minima de aprobacion del curso, de 0 a 100")
            @RequestParam(value = "approval_threshold", required = false)
            @Min(CourseGrade.MIN_THRESHOLD) @Max(CourseGrade.MAX_THRESHOLD) Integer approvalThreshold,
            Authentication authentication) {
        return ResponseEntity.ok(courseGradeQueries.getStudentGradeBreakdown(
                extractUserId(authentication), extractRoles(authentication), organizationOf(authentication), courseId, null,
                filters(null, challengeIds, mandatoryChallengeIds, rule, approvalThreshold)));
    }

    /**
     * Reads the paged attempt history of the authenticated student.
     *
     * @param courseId course cohort identifier
     * @param params page, page_size, search, state, type and challenge_id query parameters
     * @param authentication identity propagated by the Gateway
     * @return the paged attempt history and summary
     */
    @GetMapping("${app.api.private-path}/courses/{courseId}/students/me/grade/attempt-history")
    @RequirePermission(value = "engine-challenge.grade.read", legacyRoles = {"STUDENT", "PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(
            operationId = "getOwnAttemptHistory",
            summary = "Consultar el historial de intentos paginado de mi nota total",
            description = "Devuelve el historial de intentos paginado de la nota total del alumno autenticado. "
                    + "La identidad sale siempre del token, nunca de un parametro.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Historial de intentos obtenido exitosamente",
                    content = @Content(schema = @Schema(implementation = StudentAttemptHistoryResponse.class))),
            @ApiResponse(responseCode = "400", description = "Parametros de consulta fuera de rango o invalidos",
                    content = @Content),
            @ApiResponse(responseCode = "401", description = "Identidad ausente o invalida", content = @Content),
            @ApiResponse(responseCode = "403", description = "Acceso denegado o curso no asignado",
                    content = @Content)
    })
    public ResponseEntity<StudentAttemptHistoryResponse> getOwnAttemptHistory(
            @Parameter(description = "Identificador unico del curso o cohorte")
            @PathVariable("courseId") UUID courseId,
            @ParameterObject @Valid AttemptHistoryParams params,
            Authentication authentication) {
        return ResponseEntity.ok(courseGradeQueries.getOwnAttemptHistory(
                extractUserId(authentication), extractRoles(authentication), organizationOf(authentication),
                courseId, params.toQuery()));
    }

    // The single-student views resolve the student through the course access rules, so they pass
    // no roster; the cohort view passes the one the caller is rendering.
    private CourseGradeFilters filters(
            List<UUID> studentIds,
            List<UUID> challengeIds,
            List<UUID> mandatoryChallengeIds,
            CourseGradeRule rule,
            Integer approvalThreshold) {
        return CourseGradeFilters.of(studentIds, challengeIds, mandatoryChallengeIds, rule, approvalThreshold);
    }

    private UUID extractUserId(Authentication authentication) {
        try {
            return UUID.fromString(authentication.getName());
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new InvalidIdentityException(exception);
        }
    }

    private List<String> extractRoles(Authentication authentication) {
        if (authentication == null || authentication.getAuthorities() == null) {
            return List.of();
        }
        return authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .toList();
    }

    private static UUID organizationOf(Authentication authentication) {
        return CurrentUser.organizationOf(authentication);
    }
}
