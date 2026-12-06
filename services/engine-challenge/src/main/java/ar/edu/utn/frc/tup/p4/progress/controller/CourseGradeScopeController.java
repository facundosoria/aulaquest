package ar.edu.utn.frc.tup.p4.progress.controller;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.platform.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.progress.model.CourseGradeFilters;
import ar.edu.utn.frc.tup.p4.progress.service.CourseGradeQueries;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeBreakdownResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeMatrixResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeScopeRequest;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeSummaryResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradesResponse;
import ar.edu.utn.frc.tup.p4.shared.error.InvalidIdentityException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Course grade views that take their scope in the request body.
 *
 * <p>They answer exactly what the GET views of {@link CourseGradeController} answer, on the same
 * paths and with the same roles and course rules. The GET form carries the scope in the query
 * string, so a commission with a few dozen challenges builds a URL the Gateway rejects with 414 URI
 * Too Long; these POST reads carry it as JSON instead. They change nothing: POST is used only
 * because a GET body is not reliable through proxies. The GET views stay for existing callers.
 */
@RestController
@RequiredArgsConstructor
@Tag(name = "Calificaciones",
        description = "Consulta de notas totales de una comision y de su desglose por desafio")
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public class CourseGradeScopeController {
    /** Service scope that reads the grades of a whole commission (Roadmap's server-side ranking). */
    public static final String GRADES_ROSTER_SCOPE = "grades.roster.read";

    /** Shared description of the read-only POST form. */
    private static final String BODY_SCOPE = " El alcance viaja en el cuerpo para no superar el largo maximo de "
            + "la URL; es una lectura y no modifica nada. Sin cuerpo responde igual que la consulta GET sin filtros.";

    /** Course grade use cases. */
    private final CourseGradeQueries courseGradeQueries;

    /**
     * Reads the final grade of every student of a commission for the scope in the body.
     *
     * <p>Besides professors, course managers and admins, a service carrying {@value #GRADES_ROSTER_SCOPE}
     * may read it: Roadmap ranks a cohort by these grades on its own backend. A service has no course
     * assignment, so the course only has to belong to its organization.
     *
     * @param courseId course cohort identifier
     * @param scope optional scope, null for every student and challenge with attempts
     * @param page zero-based page of the inferred roster
     * @param size students per page of the inferred roster
     * @param authentication identity propagated by the Gateway
     * @return the grades of the commission
     */
    @PostMapping("${app.api.private-path}/courses/{courseId}/grades")
    @RequirePermission(value = "engine-challenge.grade-roster.read", legacyRoles = {"PROFESSOR", "ADMIN", "GESTOR"},
            serviceScopes = {GRADES_ROSTER_SCOPE})
    @PreAuthorize(GatewayPrincipal.PERSON + " or (" + GatewayPrincipal.SERVICE
            + " and hasAuthority('" + GRADES_ROSTER_SCOPE + "'))")
    @Operation(operationId = "queryCourseGrades", summary = "Consultar las notas de una comision (alcance en el cuerpo)",
            description = "Igual que GET /courses/{courseId}/grades." + BODY_SCOPE
                    + " Tambien responde a un servicio con el scope " + GRADES_ROSTER_SCOPE + ": para un servicio "
                    + "no hay asignacion que validar y el curso solo debe pertenecer a su organizacion.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Notas obtenidas exitosamente",
                    content = @Content(schema = @Schema(implementation = CourseGradesResponse.class))),
            @ApiResponse(responseCode = "400", description = "Alcance fuera de rango o cuerpo invalido",
                    content = @Content),
            @ApiResponse(responseCode = "401", description = "Identidad ausente o invalida", content = @Content),
            @ApiResponse(responseCode = "403",
                    description = "Acceso denegado, curso no asignado o servicio sin el scope " + GRADES_ROSTER_SCOPE,
                    content = @Content),
            @ApiResponse(responseCode = "404",
                    description = "Curso inexistente en la organizacion del servicio llamador", content = @Content),
            @ApiResponse(responseCode = "503", description = "Cursos no disponible para validar la asignacion",
                    content = @Content)
    })
    public ResponseEntity<CourseGradesResponse> queryCourseGrades(
            @Parameter(description = "Identificador unico del curso o cohorte") @PathVariable("courseId") UUID courseId,
            @Valid @RequestBody(required = false) CourseGradeScopeRequest scope,
            @Parameter(description = "Pagina del roster inferido, desde 0; se ignora con student_ids")
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @Parameter(description = "Alumnos por pagina del roster inferido")
            @RequestParam(defaultValue = "" + CourseGradeFilters.MAX_ROSTER_PAGE_SIZE)
            @Min(1) @Max(CourseGradeFilters.MAX_ROSTER_PAGE_SIZE) int size,
            Authentication authentication) {
        CourseGradeFilters filters = filters(scope, true).withRosterPage(page, size);
        if (GatewayPrincipal.service(authentication)) {
            return ResponseEntity.ok(courseGradeQueries.getCourseGradesForService(
                    organizationOf(authentication), courseId, filters));
        }
        return ResponseEntity.ok(courseGradeQueries.getCourseGrades(
                userId(authentication), roles(authentication), organizationOf(authentication), courseId, filters));
    }

    /**
     * Reads the students of a commission against every challenge of the scope in the body.
     *
     * @param courseId course cohort identifier
     * @param scope optional scope, null for every student and challenge with attempts
     * @param page zero-based page of the inferred roster
     * @param size students per page of the inferred roster
     * @param authentication identity propagated by the Gateway
     * @return the grade matrix of the commission
     */
    @PostMapping("${app.api.private-path}/courses/{courseId}/grades/matrix")
    @RequirePermission(value = "engine-challenge.grade-roster.read", legacyRoles = {"PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(operationId = "queryCourseGradeMatrix",
            summary = "Consultar la matriz de notas de una comision (alcance en el cuerpo)",
            description = "Igual que GET /courses/{courseId}/grades/matrix." + BODY_SCOPE)
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Matriz obtenida exitosamente",
                    content = @Content(schema = @Schema(implementation = CourseGradeMatrixResponse.class))),
            @ApiResponse(responseCode = "400", description = "Alcance fuera de rango o cuerpo invalido",
                    content = @Content),
            @ApiResponse(responseCode = "401", description = "Identidad ausente o invalida", content = @Content),
            @ApiResponse(responseCode = "403", description = "Acceso denegado o curso no asignado", content = @Content),
            @ApiResponse(responseCode = "503", description = "Cursos no disponible para validar la asignacion",
                    content = @Content)
    })
    public ResponseEntity<CourseGradeMatrixResponse> queryCourseGradeMatrix(
            @Parameter(description = "Identificador unico del curso o cohorte") @PathVariable("courseId") UUID courseId,
            @Valid @RequestBody(required = false) CourseGradeScopeRequest scope,
            @Parameter(description = "Pagina del roster inferido, desde 0; se ignora con student_ids")
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @Parameter(description = "Alumnos por pagina del roster inferido")
            @RequestParam(defaultValue = "" + CourseGradeFilters.MAX_ROSTER_PAGE_SIZE)
            @Min(1) @Max(CourseGradeFilters.MAX_ROSTER_PAGE_SIZE) int size,
            Authentication authentication) {
        return ResponseEntity.ok(courseGradeQueries.getCourseGradeMatrix(userId(authentication), roles(authentication),
                organizationOf(authentication), courseId, filters(scope, true).withRosterPage(page, size)));
    }

    /**
     * Reads the grade summary of a commission for the scope in the body.
     *
     * <p>The course dashboard and the submissions page send every challenge of the roadmap, so
     * the GET form of a course with a few dozen challenges hits the same 414 as the other reads.
     *
     * @param courseId course cohort identifier
     * @param scope optional scope, null for the challenges attempted
     * @param enrolledCount students enrolled in the course, ignored with student_ids
     * @param authentication identity propagated by the Gateway
     * @return the grade summary of the commission
     */
    @PostMapping("${app.api.private-path}/courses/{courseId}/grades/summary")
    @RequirePermission(value = "engine-challenge.grade-roster.read", legacyRoles = {"PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(operationId = "queryCourseGradeSummary",
            summary = "Consultar el resumen de notas de una comision (alcance en el cuerpo)",
            description = "Igual que GET /courses/{courseId}/grades/summary; student_ids admite hasta "
                    + CourseGradeScopeRequest.MAX_SCOPE_IDS + " alumnos y enrolled_count viaja en la URL." + BODY_SCOPE)
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Resumen de notas obtenido exitosamente",
                    content = @Content(schema = @Schema(implementation = CourseGradeSummaryResponse.class))),
            @ApiResponse(responseCode = "400", description = "Alcance fuera de rango o cuerpo invalido",
                    content = @Content),
            @ApiResponse(responseCode = "401", description = "Identidad ausente o invalida", content = @Content),
            @ApiResponse(responseCode = "403", description = "Acceso denegado o curso no asignado", content = @Content),
            @ApiResponse(responseCode = "503", description = "Cursos no disponible para validar la asignacion",
                    content = @Content)
    })
    public ResponseEntity<CourseGradeSummaryResponse> queryCourseGradeSummary(
            @Parameter(description = "Identificador unico del curso o cohorte") @PathVariable("courseId") UUID courseId,
            @Valid @RequestBody(required = false) CourseGradeScopeRequest scope,
            @Parameter(description = "Alumnos inscriptos en el curso; los que no tienen intentos cuentan como no "
                    + "iniciados. Se ignora con student_ids")
            @RequestParam(value = "enrolled_count", required = false) @Min(0) Integer enrolledCount,
            Authentication authentication) {
        return ResponseEntity.ok(courseGradeQueries.getCourseGradeSummary(userId(authentication),
                roles(authentication), organizationOf(authentication), courseId,
                filters(scope, true).withEnrolledCount(enrolledCount)));
    }

    /**
     * Reads the final grade of one student for the scope in the body.
     *
     * @param courseId course cohort identifier
     * @param studentId student the professor reviews
     * @param scope optional scope; its roster is ignored
     * @param authentication identity propagated by the Gateway
     * @return the student's final grade
     */
    @PostMapping("${app.api.private-path}/courses/{courseId}/students/{studentId}/grade")
    @RequirePermission(value = "engine-challenge.grade.read", legacyRoles = {"STUDENT", "PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(operationId = "queryStudentGrade", summary = "Consultar la nota total de un alumno (alcance en el cuerpo)",
            description = "Igual que GET /courses/{courseId}/students/{studentId}/grade; student_ids se ignora."
                    + BODY_SCOPE)
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Nota obtenida exitosamente",
                    content = @Content(schema = @Schema(implementation = CourseGradeResponse.class))),
            @ApiResponse(responseCode = "400", description = "Alcance fuera de rango o cuerpo invalido",
                    content = @Content),
            @ApiResponse(responseCode = "401", description = "Identidad ausente o invalida", content = @Content),
            @ApiResponse(responseCode = "403", description = "Acceso denegado o curso no asignado", content = @Content),
            @ApiResponse(responseCode = "503", description = "Cursos no disponible para validar la asignacion",
                    content = @Content)
    })
    public ResponseEntity<CourseGradeResponse> queryStudentGrade(
            @Parameter(description = "Identificador unico del curso o cohorte") @PathVariable("courseId") UUID courseId,
            @Parameter(description = "Identificador del alumno consultado") @PathVariable("studentId") UUID studentId,
            @Valid @RequestBody(required = false) CourseGradeScopeRequest scope,
            Authentication authentication) {
        return ResponseEntity.ok(courseGradeQueries.getStudentGrade(
                userId(authentication), roles(authentication), organizationOf(authentication), courseId, studentId, filters(scope, false)));
    }

    /**
     * Reads the final grade of the authenticated student for the scope in the body.
     *
     * @param courseId course cohort identifier
     * @param scope optional scope; its roster is ignored
     * @param authentication identity propagated by the Gateway
     * @return the caller's final grade
     */
    @PostMapping("${app.api.private-path}/courses/{courseId}/students/me/grade")
    @RequirePermission(value = "engine-challenge.grade.read", legacyRoles = {"STUDENT", "PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(operationId = "queryOwnGrade", summary = "Consultar mi nota total en un curso (alcance en el cuerpo)",
            description = "Igual que GET /courses/{courseId}/students/me/grade; la identidad sale del token y "
                    + "student_ids se ignora." + BODY_SCOPE)
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Nota obtenida exitosamente",
                    content = @Content(schema = @Schema(implementation = CourseGradeResponse.class))),
            @ApiResponse(responseCode = "400", description = "Alcance fuera de rango o cuerpo invalido",
                    content = @Content),
            @ApiResponse(responseCode = "401", description = "Identidad ausente o invalida", content = @Content),
            @ApiResponse(responseCode = "403", description = "Acceso denegado o curso no asignado", content = @Content)
    })
    public ResponseEntity<CourseGradeResponse> queryOwnGrade(
            @Parameter(description = "Identificador unico del curso o cohorte") @PathVariable("courseId") UUID courseId,
            @Valid @RequestBody(required = false) CourseGradeScopeRequest scope,
            Authentication authentication) {
        return ResponseEntity.ok(courseGradeQueries.getStudentGrade(
                userId(authentication), roles(authentication), organizationOf(authentication), courseId, null, filters(scope, false)));
    }

    /**
     * Reads the grade breakdown of one student for the scope in the body.
     *
     * @param courseId course cohort identifier
     * @param studentId student the professor reviews
     * @param scope optional scope; its roster is ignored
     * @param authentication identity propagated by the Gateway
     * @return the breakdown behind the student's final grade
     */
    @PostMapping("${app.api.private-path}/courses/{courseId}/students/{studentId}/grade/breakdown")
    @RequirePermission(value = "engine-challenge.grade.read", legacyRoles = {"STUDENT", "PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(operationId = "queryStudentGradeBreakdown",
            summary = "Consultar el desglose de la nota de un alumno (alcance en el cuerpo)",
            description = "Igual que GET /courses/{courseId}/students/{studentId}/grade/breakdown; student_ids se "
                    + "ignora." + BODY_SCOPE)
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Desglose obtenido exitosamente",
                    content = @Content(schema = @Schema(implementation = CourseGradeBreakdownResponse.class))),
            @ApiResponse(responseCode = "400", description = "Alcance fuera de rango o cuerpo invalido",
                    content = @Content),
            @ApiResponse(responseCode = "401", description = "Identidad ausente o invalida", content = @Content),
            @ApiResponse(responseCode = "403", description = "Acceso denegado o curso no asignado", content = @Content),
            @ApiResponse(responseCode = "503", description = "Cursos no disponible para validar la asignacion",
                    content = @Content)
    })
    public ResponseEntity<CourseGradeBreakdownResponse> queryStudentGradeBreakdown(
            @Parameter(description = "Identificador unico del curso o cohorte") @PathVariable("courseId") UUID courseId,
            @Parameter(description = "Identificador del alumno consultado") @PathVariable("studentId") UUID studentId,
            @Valid @RequestBody(required = false) CourseGradeScopeRequest scope,
            Authentication authentication) {
        return ResponseEntity.ok(courseGradeQueries.getStudentGradeBreakdown(
                userId(authentication), roles(authentication), organizationOf(authentication), courseId, studentId, filters(scope, false)));
    }

    /**
     * Reads the grade breakdown of the authenticated student for the scope in the body.
     *
     * @param courseId course cohort identifier
     * @param scope optional scope; its roster is ignored
     * @param authentication identity propagated by the Gateway
     * @return the breakdown behind the caller's final grade
     */
    @PostMapping("${app.api.private-path}/courses/{courseId}/students/me/grade/breakdown")
    @RequirePermission(value = "engine-challenge.grade.read", legacyRoles = {"STUDENT", "PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(operationId = "queryOwnGradeBreakdown",
            summary = "Consultar el desglose de mi nota total (alcance en el cuerpo)",
            description = "Igual que GET /courses/{courseId}/students/me/grade/breakdown; la identidad sale del "
                    + "token y student_ids se ignora." + BODY_SCOPE)
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Desglose obtenido exitosamente",
                    content = @Content(schema = @Schema(implementation = CourseGradeBreakdownResponse.class))),
            @ApiResponse(responseCode = "400", description = "Alcance fuera de rango o cuerpo invalido",
                    content = @Content),
            @ApiResponse(responseCode = "401", description = "Identidad ausente o invalida", content = @Content),
            @ApiResponse(responseCode = "403", description = "Acceso denegado o curso no asignado", content = @Content)
    })
    public ResponseEntity<CourseGradeBreakdownResponse> queryOwnGradeBreakdown(
            @Parameter(description = "Identificador unico del curso o cohorte") @PathVariable("courseId") UUID courseId,
            @Valid @RequestBody(required = false) CourseGradeScopeRequest scope,
            Authentication authentication) {
        return ResponseEntity.ok(courseGradeQueries.getStudentGradeBreakdown(
                userId(authentication), roles(authentication), organizationOf(authentication), courseId, null, filters(scope, false)));
    }

    /**
     * Converts the body into the filters the queries use, dropping repeated identifiers.
     * Single-student views resolve the student through the course access rules, so they take no roster.
     *
     * @param scope body received, or null when the caller sent none
     * @param withStudents whether the view takes a roster
     * @return the normalized filters
     */
    static CourseGradeFilters filters(CourseGradeScopeRequest scope, boolean withStudents) {
        if (scope == null) {
            return CourseGradeFilters.empty();
        }
        return CourseGradeFilters.of(withStudents ? scope.studentIds() : null, scope.challengeIds(),
                scope.mandatoryChallengeIds(), scope.rule(), scope.approvalThreshold());
    }

    private static UUID organizationOf(Authentication authentication) {
        return CurrentUser.organizationOf(authentication);
    }

    private static UUID userId(Authentication authentication) {
        try {
            return UUID.fromString(authentication.getName());
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new InvalidIdentityException(exception);
        }
    }

    private static List<String> roles(Authentication authentication) {
        if (authentication == null || authentication.getAuthorities() == null) {
            return List.of();
        }
        return authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .toList();
    }
}
