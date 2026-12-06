package ar.edu.utn.frc.tup.p4.progress.controller;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.platform.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.progress.model.CourseChallengeAttemptFilter;
import ar.edu.utn.frc.tup.p4.progress.service.CourseAttemptQueries;
import ar.edu.utn.frc.tup.p4.progress.service.OwnAttemptQueries;
import ar.edu.utn.frc.tup.p4.progress.service.ProgressQueries;
import ar.edu.utn.frc.tup.p4.progress.service.StudentDeadlineQueries;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptDetailResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.ChallengeTrackingSummaryResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.CourseAttemptResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.StudentLatestAttemptResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.StudentAttemptPageResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseProgressPageResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.StudentDeadlinesResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.error.InvalidIdentityException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * HTTP controller for progress views, attempt histories, and deadlines.
 */
@RestController
@RequiredArgsConstructor
@Tag(name = "Progreso e Historial",
        description = "Endpoints para consulta de progreso en cursos e historial de intentos")
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public class ProgressController {
    /** Response header with the total of a paged list. */
    static final String TOTAL_COUNT_HEADER = "X-Total-Count";

    /** Largest page of the own attempt history. */
    private static final int MAX_OWN_ATTEMPTS_PAGE_SIZE = 48;
    /** Largest page of course progress; every challenge on it is recalculated. */
    private static final int MAX_COURSE_PROGRESS_PAGE_SIZE = 48;
    /** Longest title fragment the own attempt history searches for. */
    private static final int MAX_OWN_ATTEMPTS_SEARCH_LENGTH = 120;
    /** Maximum number of challenge identifiers allowed per deadlines request. */
    private static final int MAX_DEADLINE_CHALLENGES = 200;
    /** Maximum number of student identifiers allowed in a course challenge attempts filter. */
    private static final int MAX_ATTEMPT_STUDENTS = 100;

    /** Use cases for progress and history requests. */
    private final ProgressQueries progressQueries;
    /** Queries for course attempt reviews by professors. */
    private final CourseAttemptQueries courseAttemptQueries;
    /** Student's own attempt history across courses. */
    private final OwnAttemptQueries ownAttemptQueries;
    /** Student's own challenge deadlines for the schedule view. */
    private final StudentDeadlineQueries studentDeadlineQueries;

    /**
     * Reads paged challenge progress for one course context for students, professors, gestores, or admins.
     *
     * @param courseId course identifier
     * @param studentIdQuery requested student identifier (required for professors and gestores)
     * @param alumnoIdQuery Spanish alias for the requested student (required for professors and gestores)
     * @param page zero-based page number
     * @param size page size bounded by {@link #MAX_COURSE_PROGRESS_PAGE_SIZE}
     * @param authentication identity propagated by the Gateway
     * @return the progress page
     */
    @GetMapping("${app.api.private-path}/courses/{courseId}/progress")
    @RequirePermission(value = "engine-challenge.progress.read", legacyRoles = {"STUDENT", "PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(
            summary = "Consultar el progreso del alumno en un curso",
            description = "Devuelve el progreso paginado de los desafios de un curso. "
                    + "Para alumnos, el identificador se toma siempre del token; "
                    + "los profesores y gestores solo pueden consultar alumnos de cursos a los que estan asignados.")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Progreso obtenido exitosamente",
                    content = @Content(schema = @Schema(implementation = CourseProgressPageResponse.class))),
            @ApiResponse(responseCode = "400", description = "Pagina o tamano de pagina fuera de rango", content = @Content),
            @ApiResponse(responseCode = "401", description = "Identidad ausente o invalida", content = @Content),
            @ApiResponse(responseCode = "403", description = "Acceso denegado o curso no asignado", content = @Content),
            @ApiResponse(responseCode = "404", description = "Curso no encontrado", content = @Content)
    })
    public ResponseEntity<CourseProgressPageResponse> getCourseProgress(
            @Parameter(description = "Identificador unico del curso")
            @PathVariable("courseId") UUID courseId,
            @Parameter(description = "Identificador del alumno objetivo (requerido para profesores y gestores)")
            @RequestParam(value = "studentId", required = false) UUID studentIdQuery,
            @RequestParam(value = "alumnoId", required = false) UUID alumnoIdQuery,
            @Parameter(description = "Numero de pagina, desde 0")
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @Parameter(description = "Cantidad de elementos por pagina, de 1 a 48")
            @RequestParam(defaultValue = "10") @Min(1) @Max(MAX_COURSE_PROGRESS_PAGE_SIZE) int size,
            Authentication authentication) {
        UUID targetStudentId = studentIdQuery != null ? studentIdQuery : alumnoIdQuery;
        UUID requesterId = extractUserId(authentication);
        Collection<String> roles = extractRoles(authentication);
        Pageable pageable = PageRequest.of(page, size);
        CourseProgressPageResponse response = progressQueries.getCourseProgress(
                requesterId, roles, organizationOf(authentication), courseId, targetStudentId, pageable);
        return ResponseEntity.ok(response);
    }

    /**
     * Reads the chronological attempt history for one challenge for students, professors, gestores, or admins.
     *
     * @param challengeId challenge identifier
     * @param courseIdQuery course identifier
     * @param cursoIdQuery Spanish alias for the course identifier
     * @param studentIdQuery requested student identifier (required for professors and gestores)
     * @param alumnoIdQuery Spanish alias for the requested student (required for professors and gestores)
     * @param authentication identity propagated by the Gateway
     * @return the ordered attempt history
     */
    @GetMapping("${app.api.private-path}/challenges/{challengeId}/attempts")
    @RequirePermission(value = "engine-challenge.attempt-history.read",
            legacyRoles = {"STUDENT", "PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(
            summary = "Consultar el historial de intentos de un desafio",
            description = "Devuelve el historial cronologico de intentos de un desafio en un curso. "
                    + "Incluye duracion en minutos, nota original y nota efectiva que cuenta, y veredictos. "
                    + "Los intentos cerrados por vencimiento figuran con su motivo de cierre y sin veredicto.")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Historial obtenido exitosamente",
                    content = @Content(array = @ArraySchema(
                            schema = @Schema(implementation = AttemptDetailResponse.class)))),
            @ApiResponse(responseCode = "401", description = "Identidad ausente o invalida", content = @Content),
            @ApiResponse(responseCode = "403", description = "Acceso denegado o curso no asignado", content = @Content),
            @ApiResponse(responseCode = "409", description = "El desafio no pertenece al curso", content = @Content)
    })
    public ResponseEntity<List<AttemptDetailResponse>> getChallengeAttemptHistory(
            @Parameter(description = "Identificador unico del desafio")
            @PathVariable("challengeId") UUID challengeId,
            @Parameter(description = "Identificador unico del curso")
            @RequestParam(value = "courseId", required = false) UUID courseIdQuery,
            @RequestParam(value = "cursoId", required = false) UUID cursoIdQuery,
            @Parameter(description = "Identificador del alumno objetivo (requerido para profesores y gestores)")
            @RequestParam(value = "studentId", required = false) UUID studentIdQuery,
            @RequestParam(value = "alumnoId", required = false) UUID alumnoIdQuery,
            Authentication authentication) {
        UUID courseId = courseIdQuery != null ? courseIdQuery : cursoIdQuery;
        UUID targetStudentId = studentIdQuery != null ? studentIdQuery : alumnoIdQuery;
        UUID requesterId = extractUserId(authentication);
        Collection<String> roles = extractRoles(authentication);
        List<AttemptDetailResponse> history = progressQueries.getChallengeAttemptHistory(
                requesterId, roles, organizationOf(authentication), challengeId, courseId, targetStudentId);
        return ResponseEntity.ok(history);
    }

    /**
     * Reads all attempts of a challenge within a course context for professor, gestor or administrator review.
     *
     * @param courseId course identifier
     * @param challengeId challenge identifier
     * @param status optional status filter
     * @param studentIds optional students to keep, at most 100
     * @param page zero-based page
     * @param size attempts per page
     * @param authentication identity propagated by the Gateway
     * @return one page of course challenge attempts
     */
    @GetMapping("${app.api.private-path}/courses/{courseId}/challenges/{challengeId}/attempts")
    @RequirePermission(value = "engine-challenge.course-attempt.read", legacyRoles = {"PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(
            operationId = "getCourseChallengeAttempts",
            summary = "Consultar los intentos de un desafio en un curso",
            description = "Devuelve todos los intentos de un desafio en el contexto de un curso para revision docente. "
                    + "Permite a los profesores y gestores asignados al curso o administradores auditar el desempeno, "
                    + "calificaciones, veredictos y tiempos de todos los alumnos. Pagina con page y size; el header "
                    + "X-Total-Count informa el total para recorrer todas las paginas.")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Listado de intentos del curso obtenido exitosamente",
                    content = @Content(array = @ArraySchema(
                            schema = @Schema(implementation = CourseAttemptResponse.class)))),
            @ApiResponse(responseCode = "401", description = "Identidad ausente o invalida", content = @Content),
            @ApiResponse(responseCode = "403", description = "Acceso denegado o profesor/gestor no asignado al curso", content = @Content),
            @ApiResponse(responseCode = "404", description = "Desafio no encontrado", content = @Content)
    })
    public ResponseEntity<List<CourseAttemptResponse>> getCourseChallengeAttempts(
            @Parameter(description = "Identificador unico del curso")
            @PathVariable("courseId") UUID courseId,
            @Parameter(description = "Identificador unico del desafio")
            @PathVariable("challengeId") UUID challengeId,
            @Parameter(description = "Filtro opcional por estado del intento (COMPLETED, STARTED, etc.)")
            @RequestParam(value = "status", required = false) AttemptStatus status,
            @Parameter(description = "Alumnos a conservar, hasta 100; sin valor no restringe por alumno")
            @RequestParam(value = "student_ids", required = false) @Size(max = MAX_ATTEMPT_STUDENTS) List<UUID> studentIds,
            @Parameter(description = "Pagina, desde 0")
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @Parameter(description = "Intentos por pagina")
            @RequestParam(defaultValue = "" + CourseAttemptQueries.MAX_PAGE_SIZE)
            @Min(1) @Max(CourseAttemptQueries.MAX_PAGE_SIZE) int size,
            Authentication authentication) {
        UUID requesterId = extractUserId(authentication);
        Collection<String> roles = extractRoles(authentication);
        CourseChallengeAttemptFilter filter = new CourseChallengeAttemptFilter(
                status, studentIds == null ? null : new java.util.LinkedHashSet<>(studentIds));
        return paged(courseAttemptQueries.getCourseChallengeAttempts(
                requesterId, roles, organizationOf(authentication), courseId, challengeId, filter, PageRequest.of(page, size)));
    }

    // The total lets a caller walk every page of a course larger than one page (06-H8).
    private static <T> ResponseEntity<List<T>> paged(Page<T> page) {
        return ResponseEntity.ok().header(TOTAL_COUNT_HEADER, String.valueOf(page.getTotalElements()))
                .body(page.getContent());
    }

    /**
     * Lists the attempts of a whole course that wait for a correction for professors, gestores or admins.
     *
     * @param courseId course identifier
     * @param status optional lifecycle filter; without it the attempts pending correction are listed
     * @param queue optional order, challenges and students of the queue and how they combine
     * @param page zero-based page
     * @param size attempts per page
     * @param authentication identity propagated by the Gateway
     * @return the matching attempts of every student in the course
     */
    @GetMapping("${app.api.private-path}/courses/{courseId}/attempts")
    @RequirePermission(value = "engine-challenge.attempt-queue.read", legacyRoles = {"PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(
            operationId = "listCourseAttempts",
            summary = "Consultar los intentos de una comision",
            description = "Devuelve los intentos de todos los alumnos del curso, mas nuevos primero. Sin filtro de "
                    + "estado lista los que esperan correccion o nota manual, que es la cola de pendientes del "
                    + "profesor; el parametro status acepta una lista separada por comas. Con sort=submitted_at_asc "
                    + "devuelve primero la entrega mas antigua, para corregir la cola por orden de llegada, y deja "
                    + "al final los intentos sin entrega; submitted_at_desc devuelve primero la mas reciente. Los "
                    + "parametros challenge_ids y student_ids restringen la cola a esos desafios y alumnos del curso "
                    + "y match decide si se exigen ambos (all) o alcanza con uno (any). Pagina con page y size; el "
                    + "header X-Total-Count informa el total para recorrer todas las paginas.")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Listado de intentos del curso obtenido exitosamente",
                    content = @Content(array = @ArraySchema(
                            schema = @Schema(implementation = CourseAttemptResponse.class)))),
            @ApiResponse(responseCode = "400", description = "Estado de intento, orden o match invalido",
                    content = @Content),
            @ApiResponse(responseCode = "401", description = "Identidad ausente o invalida", content = @Content),
            @ApiResponse(responseCode = "403", description = "Acceso denegado o profesor/gestor no asignado al curso",
                    content = @Content)
    })
    public ResponseEntity<List<CourseAttemptResponse>> getCourseAttempts(
            @Parameter(description = "Identificador unico del curso")
            @PathVariable("courseId") UUID courseId,
            @Parameter(description = "Estados de intento a incluir, separados por coma")
            @RequestParam(value = "status", required = false) List<AttemptStatus> status,
            @ParameterObject @Valid CourseAttemptQueueParams queue,
            @Parameter(description = "Pagina, desde 0")
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @Parameter(description = "Intentos por pagina")
            @RequestParam(defaultValue = "" + CourseAttemptQueries.MAX_PAGE_SIZE)
            @Min(1) @Max(CourseAttemptQueries.MAX_PAGE_SIZE) int size,
            Authentication authentication) {
        UUID requesterId = extractUserId(authentication);
        Collection<String> roles = extractRoles(authentication);
        return paged(courseAttemptQueries.getCourseAttempts(
                requesterId, roles, organizationOf(authentication), courseId, status,
                queue.filter(), queue.pageable(page, size)));
    }

    /**
     * Pages the latest attempt of every student of a challenge in a course for submission tracking.
     *
     * @param courseId course identifier
     * @param challengeId challenge identifier
     * @param params optional students, latest-attempt states, order and page
     * @param authentication identity propagated by the Gateway
     * @return one page of students with their latest attempt
     */
    @GetMapping("${app.api.private-path}/courses/{courseId}/challenges/{challengeId}/students/latest-attempts")
    @RequirePermission(value = "engine-challenge.course-attempt.read", legacyRoles = {"PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(
            operationId = "listStudentLatestAttempts",
            summary = "Consultar el ultimo intento de cada alumno en un desafio",
            description = "Devuelve una fila por alumno con su ultimo intento del desafio en la comision y la "
                    + "cantidad de intentos que hizo, para el seguimiento de entregas. El ultimo intento es el de "
                    + "mayor numero; sin numeros comparables gana el que se esta preparando y despues el mas reciente. "
                    + "El filtro status se aplica al ultimo intento y sort acepta started_at_desc (por defecto), "
                    + "status, score_desc y score_asc. Pagina con page y size; el header X-Total-Count informa la "
                    + "cantidad de alumnos tras los filtros.")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Ultimos intentos obtenidos exitosamente",
                    content = @Content(array = @ArraySchema(
                            schema = @Schema(implementation = StudentLatestAttemptResponse.class)))),
            @ApiResponse(responseCode = "400", description = "Estado, orden o pagina invalidos", content = @Content),
            @ApiResponse(responseCode = "401", description = "Identidad ausente o invalida", content = @Content),
            @ApiResponse(responseCode = "403", description = "Acceso denegado o profesor/gestor no asignado al curso",
                    content = @Content),
            @ApiResponse(responseCode = "404", description = "Desafio no encontrado", content = @Content)
    })
    public ResponseEntity<List<StudentLatestAttemptResponse>> listStudentLatestAttempts(
            @Parameter(description = "Identificador unico del curso")
            @PathVariable("courseId") UUID courseId,
            @Parameter(description = "Identificador unico del desafio")
            @PathVariable("challengeId") UUID challengeId,
            @ParameterObject @Valid StudentLatestAttemptParams params,
            Authentication authentication) {
        return paged(courseAttemptQueries.getStudentLatestAttempts(
                extractUserId(authentication), extractRoles(authentication), organizationOf(authentication),
                courseId, challengeId, params.filter(), params.pageable()));
    }

    /**
     * Counts the students of a challenge by the state of their latest attempt.
     *
     * @param courseId course identifier
     * @param challengeId challenge identifier
     * @param authentication identity propagated by the Gateway
     * @return the students with attempts and how many are solving, pending and finished
     */
    @GetMapping("${app.api.private-path}/courses/{courseId}/challenges/{challengeId}/attempts/summary")
    @RequirePermission(value = "engine-challenge.course-attempt.read", legacyRoles = {"PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(
            operationId = "getChallengeTrackingSummary",
            summary = "Consultar el resumen de seguimiento de un desafio",
            description = "Cuenta los alumnos del desafio segun su ultimo intento: resolviendo (en preparacion o en "
                    + "curso), pendientes (esperan correccion) y terminados. Los alumnos sin intentos no los conoce "
                    + "el motor.")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Resumen obtenido exitosamente",
                    content = @Content(schema = @Schema(implementation = ChallengeTrackingSummaryResponse.class))),
            @ApiResponse(responseCode = "401", description = "Identidad ausente o invalida", content = @Content),
            @ApiResponse(responseCode = "403", description = "Acceso denegado o profesor/gestor no asignado al curso",
                    content = @Content),
            @ApiResponse(responseCode = "404", description = "Desafio no encontrado", content = @Content)
    })
    public ResponseEntity<ChallengeTrackingSummaryResponse> getChallengeTrackingSummary(
            @Parameter(description = "Identificador unico del curso")
            @PathVariable("courseId") UUID courseId,
            @Parameter(description = "Identificador unico del desafio")
            @PathVariable("challengeId") UUID challengeId,
            Authentication authentication) {
        return ResponseEntity.ok(courseAttemptQueries.getChallengeTrackingSummary(
                extractUserId(authentication), extractRoles(authentication), organizationOf(authentication),
                courseId, challengeId));
    }

    /**
     * Pages the authenticated student's attempts across all courses.
     *
     * @param page zero-based page
     * @param size bounded page size
     * @param status optional lifecycle filter
     * @param type optional challenge type
     * @param search title fragment
     * @param authentication gateway identity
     * @return own history page
     */
    @GetMapping("${app.api.private-path}/attempts/me")
    @RequirePermission(value = "engine-challenge.my-attempt.read", legacyRoles = {"STUDENT"})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(operationId = "getOwnAttempts", summary = "List my attempts",
            description = "Pages the authenticated student's attempts across courses and challenges, newest first. "
                    + "Student identity comes exclusively from the session.")
    public ResponseEntity<StudentAttemptPageResponse> getOwnAttempts(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "12") @Min(1) @Max(MAX_OWN_ATTEMPTS_PAGE_SIZE) int size,
            @RequestParam(required = false) AttemptStatus status,
            @RequestParam(required = false) ChallengeType type,
            @RequestParam(defaultValue = "") @Size(max = MAX_OWN_ATTEMPTS_SEARCH_LENGTH) String search,
            Authentication authentication) {
        return ResponseEntity.ok(ownAttemptQueries.getOwnAttempts(extractUserId(authentication),
                extractRoles(authentication), organizationOf(authentication), status, type, search, PageRequest.of(page, size)));
    }

    /**
     * Reads challenge deadlines and student progress for the authenticated student's schedule timeline.
     *
     * @param challengeIds candidate challenge identifiers, up to 200
     * @param courseId optional course or cohort identifier
     * @param authentication identity propagated by the Gateway
     * @return deadlines for challenges that define a due date
     */
    @GetMapping("${app.api.private-path}/students/me/deadlines")
    @RequirePermission(value = "engine-challenge.my-attempt.read", legacyRoles = {"STUDENT"})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(operationId = "getOwnDeadlines", summary = "Consultar fechas limite de desafios para mi agenda",
            description = "Devuelve las fechas limite de los desafios consultados para la agenda del alumno. "
                    + "La identidad del alumno se toma exclusivamente del token.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Fechas limite obtenidas exitosamente",
                    content = @Content(schema = @Schema(implementation = StudentDeadlinesResponse.class))),
            @ApiResponse(responseCode = "400", description = "Lista de identificadores fuera de rango", content = @Content),
            @ApiResponse(responseCode = "401", description = "Identidad ausente o invalida", content = @Content),
            @ApiResponse(responseCode = "403", description = "Acceso denegado", content = @Content)
    })
    public ResponseEntity<StudentDeadlinesResponse> getOwnDeadlines(
            @Parameter(description = "Desafios a incluir, separados por coma")
            @RequestParam("challenge_ids")
            @NotEmpty
            @Size(max = MAX_DEADLINE_CHALLENGES) List<UUID> challengeIds,
            @Parameter(description = "Identificador opcional del curso o cohorte")
            @RequestParam(value = "course_id", required = false) UUID courseId,
            Authentication authentication) {
        return ResponseEntity.ok(studentDeadlineQueries.getOwnDeadlines(
                extractUserId(authentication),
                extractRoles(authentication),
                organizationOf(authentication),
                challengeIds,
                courseId));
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
