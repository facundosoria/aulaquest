package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.security.PermissionCheck;
import ar.edu.utn.frc.tup.p4.security.Permissions;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.corrections.AcceptSuggestionRequest;
import ar.edu.utn.frc.tup.p4.dtos.corrections.BulkRectifyRequest;
import ar.edu.utn.frc.tup.p4.dtos.corrections.BulkRectifyResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.CorrectionHistoryResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.GradeRectificationResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.PendingByContentResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.PendingCorrectionResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.ReanalysisResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.ReanalyzeRequest;
import ar.edu.utn.frc.tup.p4.dtos.corrections.RecalculationConflictResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.SettleCorrectionRequest;
import ar.edu.utn.frc.tup.p4.dtos.corrections.SettledCorrectionResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.SettledAnswerResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.SettledVersionResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.TotalGradeConflictResponse;
import ar.edu.utn.frc.tup.p4.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.security.OrganizationGuard;
import ar.edu.utn.frc.tup.p4.services.BulkRectificationService;
import ar.edu.utn.frc.tup.p4.services.GradedCorrectionQueue;
import ar.edu.utn.frc.tup.p4.services.ManualCorrectionService;
import ar.edu.utn.frc.tup.p4.services.RecalculationConflictReader;
import ar.edu.utn.frc.tup.p4.services.SuggestionReanalysisService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * HU36 y D25 - La cola de correccion manual del profesor, con el alumno de cada respuesta.
 *
 * <p>El profesor es el que trae el gateway: nunca uno que venga en la request. La cola
 * solo tiene lo de sus propios contenidos y no identifica al alumno (CI-75).</p>
 */
@CoursesUnavailableResponse
@RestController
@RequiredArgsConstructor
@RequestMapping(value = "${app.paths.corrections}", produces = CorrectionController.JSON)
public class CorrectionController {

    /** Codigo HTTP 200 OK para OpenAPI. */
    private static final String CODE_200 = "200";

    /** Codigo HTTP 202 Accepted para OpenAPI. */
    private static final String CODE_202 = "202";

    /** Codigo HTTP 400 Bad Request para OpenAPI. */
    private static final String CODE_400 = "400";

    /** Codigo HTTP 401 Unauthorized para OpenAPI. */
    private static final String CODE_401 = "401";

    /** Codigo HTTP 403 Forbidden para OpenAPI. */
    private static final String CODE_403 = "403";

    /** Codigo HTTP 404 Not Found para OpenAPI. */
    private static final String CODE_404 = "404";

    /** Codigo HTTP 409 Conflict para OpenAPI. */
    private static final String CODE_409 = "409";

    /** Tipo de contenido del cuerpo de los pedidos y las respuestas. */
    static final String JSON = "application/json";

    /** Descripcion documentada del 403 de quien no es profesor. */
    private static final String NOT_PROFESSOR = "Quien llama no es profesor";

    /** Descripcion documentada del 404 de una correccion inexistente. */
    private static final String NO_CORRECTION = "No existe la correccion";

    /** Solo un profesor que llega como usuario, no como servicio. */
    private static final String PROFESSOR_USER = "hasRole('PROFESSOR') and principal.user";

    /** Descripcion de 401: falta identidad del gateway. */
    private static final String MISSING_IDENTITY = "Falta la identidad de quien llama";

    /**
     * Issue #201: los dos alcances de la cola. Sin curso no se le pregunta a Cursos por cada curso del profesor,
     * para que la cola personal no dependa de Cursos y siga la misma regla que el resto de los listados.
     */
    private static final String QUEUE_SCOPE = " Alcance (issue #201): sin cohortId trae solo los contenidos propios sin "
            + "curso (por ejemplo, las copias del marketplace); los contenidos de un curso no aparecen y la respuesta "
            + "puede ser una lista vacia aunque el curso tenga pendientes. Para la cola de un curso, cohortId es "
            + "obligatorio.";

    /** Issue #201: como se documenta el parametro del curso en la cola. */
    private static final String QUEUE_COHORT_ID = "Curso de la cola. Obligatorio para ver los contenidos de un curso: "
            + "sin el solo vienen los contenidos propios sin curso";

    /** Issue #201: el 403 de la cola, que con curso tambien exige ser docente del curso. */
    private static final String QUEUE_FORBIDDEN = "Quien llama no es profesor o, con cohortId, no es docente del "
            + "curso (cohortId: item.course.not_teacher)";

    /** La cola de correccion. */
    private final ManualCorrectionService corrections;

    /** CI-75 / HU56: la rectificacion masiva de respuestas con nota. */
    private final BulkRectificationService bulkRectifications;

    /** HU123: la cola con las respuestas ya corregidas en su lugar. */
    private final GradedCorrectionQueue gradedQueue;

    /** HU53: conflictos que requieren una decision docente, tambien en entregas ya calificadas. */
    private final RecalculationConflictReader recalculations;

    /** HU112: the organization of every resource named by id. */
    private final OrganizationGuard organizations;

    /** Re-analisis de la sugerencia de la IA. */
    private final SuggestionReanalysisService reanalyses;

    /** HU112: the any-of permission check of the history and the rectifications. */
    private final PermissionCheck permissions;

    /**
     * CI-75 / HU56: respuestas propias con nota, para rectificar por la ruta habitual de HU34.
     * @param teacher profesor del gateway
     * @param contentId contenido solicitado
     * @param cohortId curso opcional
     * @return lista plana anonima, en orden estable por correction_id
     */
    @Operation(summary = "Respuestas con nota asentada para rectificar",
            description = "Respuestas OPEN_ANSWER y SHORT_ANSWER con puntaje asentado, solo de contenidos del profesor. "
                    + "Las cortas indican AUTO hasta su rectificacion docente y TEACHER desde entonces. "
                    + "Devuelve una lista plana ordenada por correction_id aleatorio, "
                    + "sin identidad del alumno, identificadores de entrega ni tiempos. Un contenido ajeno o inexistente "
                    + "devuelve una lista vacia. Se rectifica por POST /corrections/{id} con points y reason (HU34).")
    @ApiResponses({
            @ApiResponse(responseCode = CODE_200, description = "Respuestas, posiblemente vacias",
                    content = @Content(array = @ArraySchema(schema = @Schema(implementation = SettledAnswerResponse.class)))),
            @ApiResponse(responseCode = CODE_400, description = "content_id obligatorio y con formato UUID",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CODE_401, description = MISSING_IDENTITY,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CODE_403, description = "Se requiere un usuario PROFESSOR",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @GetMapping("/settled")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.CORRECTION_READ,
            legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR, Permissions.ADMIN})
    public ResponseEntity<List<SettledAnswerResponse>> settled(
            @AuthenticationPrincipal final GatewayPrincipal teacher,
            @RequestParam("content_id") final UUID contentId,
            @RequestParam(required = false) final UUID cohortId) {
        return ResponseEntity.ok(corrections.settled(organizations.callerOrganization(teacher), teacher.id(), contentId, cohortId));
    }

    /**
     * Las versiones del cuestionario de un desafio con intentos en el curso, para elegir cual rectificar.
     * @param teacher docente del gateway
     * @param challengeId desafio del motor
     * @param cohortId curso
     * @return versiones con intentos, de la mas nueva a la mas vieja
     */
    @Operation(summary = "Versiones del cuestionario con intentos en el curso",
            description = "Lista las versiones del cuestionario de un desafio que tienen entregas en el curso, de la mas "
                    + "nueva a la mas vieja. Lee cualquier docente o gestor del curso, no solo el autor. Cada content_id "
                    + "se usa en GET /corrections/settled.")
    @ApiResponses({
            @ApiResponse(responseCode = CODE_200, description = "Versiones, posiblemente vacias",
                    content = @Content(array = @ArraySchema(schema = @Schema(implementation = SettledVersionResponse.class)))),
            @ApiResponse(responseCode = CODE_400, description = "challenge_id y cohortId obligatorios y con formato UUID",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CODE_401, description = MISSING_IDENTITY,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CODE_403, description = "Quien llama no puede leer el curso",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @GetMapping("/settled/versions")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.CORRECTION_READ,
            legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR, Permissions.ADMIN})
    public ResponseEntity<List<SettledVersionResponse>> settledVersions(
            @AuthenticationPrincipal final GatewayPrincipal teacher,
            @RequestParam("challenge_id") final UUID challengeId,
            @RequestParam final UUID cohortId) {
        return ResponseEntity.ok(corrections.settledVersions(organizations.callerOrganization(teacher), teacher.id(),
                challengeId, cohortId));
    }

    /**
     * CI-75 / HU56: rectificacion masiva de respuestas con nota asentada, cada una en su propia transaccion.
     * @param teacher profesor autenticado del gateway
     * @param request parametros de la rectificacion masiva
     * @return 200 con resultado consolidado y detalle ordenado por correction_id
     */
    @Operation(summary = "Rectificacion masiva de respuestas con nota asentada",
            description = "Rectifica en lote respuestas de una misma pregunta (OPEN_ANSWER o SHORT_ANSWER) de un contenido del profesor. "
                    + "Soporta modos FULL_SCORE (maximo de la pregunta), ZERO (0 puntos) y POINTS (puntaje fijo validado por item). "
                    + "Requiere question_id obligatoria. El motivo es opcional y admite hasta 2000 caracteres; "
                    + "si esta vacio o solo tiene espacios, "
                    + "se guarda como null y se envia al Motor el texto estandar. "
                    + "El tope maximo de respuestas por solicitud es configurable (app.correction.bulk-max-size). "
                    + "Procesa cada respuesta en su propia transaccion (respuesta parcial 200). "
                    + "Respuestas inexistentes, de otra pregunta o de otro contenido devuelven NOT_FOUND por item.")
    @ApiResponses({
            @ApiResponse(responseCode = CODE_200, description = "Resultado consolidado de la rectificacion masiva",
                    content = @Content(schema = @Schema(implementation = BulkRectifyResponse.class))),
            @ApiResponse(responseCode = CODE_400,
                    description = "Solicitud invalida: errores de campo en errors[]. El tope superado lleva "
                            + "THEORY_CORRECTION_BULK_TOO_LARGE y params.max con el limite configurado",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CODE_401, description = MISSING_IDENTITY,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CODE_403, description = "Se requiere un usuario PROFESSOR",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PostMapping("/bulk")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.CORRECTION_WRITE, legacyRoles = Permissions.PROFESSOR)
    public ResponseEntity<BulkRectifyResponse> bulk(
            @AuthenticationPrincipal final GatewayPrincipal teacher,
            @Valid @RequestBody final BulkRectifyRequest request) {
        return ResponseEntity.ok(bulkRectifications.bulkRectify(organizations.callerOrganization(teacher), teacher.id(), request));
    }

    /**
     * Consulta los puntajes propios incompatibles sin revelar alumno, intento ni fecha de entrega (HU56).
     * @param teacher identidad del gateway
     * @param cohortId curso opcional
     * @return correcciones anonimas para resolver por la ruta habitual de HU34
     */
    @Operation(summary = "Conflictos de recalculo del profesor",
            description = "HU53: devuelve las preguntas manuales cuyo puntaje supera un maximo pendiente. "
                    + "Incluye notas ya calificadas y pendientes; solo contenidos propios. Se resuelve por POST /corrections/{id}. "
                    + "No identifica al alumno ni agrupa respuestas por intento (HU56).")
    @ApiResponses(value = {
            @ApiResponse(responseCode = CODE_200, description = "Conflictos, posiblemente vacios",
                    content = @Content(array = @ArraySchema(schema = @Schema(implementation = RecalculationConflictResponse.class)))),
            @ApiResponse(responseCode = CODE_401, description = MISSING_IDENTITY,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CODE_403, description = NOT_PROFESSOR,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @GetMapping("/recalculation-conflicts")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.CORRECTION_READ,
            legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR, Permissions.ADMIN})
    public ResponseEntity<List<RecalculationConflictResponse>> recalculationConflicts(
            @AuthenticationPrincipal final GatewayPrincipal teacher,
            @RequestParam(required = false) final UUID cohortId) {
        return ResponseEntity.ok(recalculations.conflicts(organizations.callerOrganization(teacher), teacher.id(), cohortId));
    }

    /**
     * O-6: lista las notas totales manuales pendientes de decision sin identificar al alumno.
     * @param teacher profesor del gateway
     * @param cohortId curso opcional: con curso, lo que ve cualquier lector del curso
     * @return notas manuales y calculadas por correccion anonima
     */
    @Operation(summary = "Conflictos de nota total manual",
            description = "O-6: muestra la nota manual vigente y la calculada por HU53 en intentos de contenidos propios. "
                    + "Se resuelve por POST /attempts/{attemptId}/total-grade-conflict con el attempt_id de cada fila.")
    @ApiResponses({
            @ApiResponse(responseCode = CODE_200, description = "Conflictos de nota total",
                    content = @Content(array = @ArraySchema(schema = @Schema(implementation = TotalGradeConflictResponse.class)))),
            @ApiResponse(responseCode = CODE_401, description = MISSING_IDENTITY,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CODE_403, description = NOT_PROFESSOR,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @GetMapping("/total-grade-conflicts")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.CORRECTION_READ,
            legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR, Permissions.ADMIN})
    public ResponseEntity<List<TotalGradeConflictResponse>> totalGradeConflicts(
            @AuthenticationPrincipal final GatewayPrincipal teacher,
            @RequestParam(required = false) final UUID cohortId) {
        return ResponseEntity.ok(recalculations.totalGradeConflicts(organizations.callerOrganization(teacher),
                teacher.id(), cohortId));
    }

    /**
     * Las respuestas abiertas que esperan la nota del profesor, de la mas vieja a la mas nueva.
     *
     * @param teacher       quien llama, armado por el filtro de identidad
     * @param cohortId      curso; sin el, solo los contenidos propios sin curso (issue #201)
     * @param includeGraded HU123: si trae tambien las ya corregidas, con su nota y su devolucion
     * @param page          pagina opcional, base 0
     * @param size          tamano de pagina opcional
     * @return 200 con la cola, entera o paginada; vacia si no hay nada pendiente
     */
    @Operation(
            summary = "Cola de correccion manual del profesor",
            description = "Devuelve las respuestas abiertas pendientes de los contenidos del profesor que llama, "
                    + "de la mas antigua a la mas nueva (HU36-CA1). "
                    + "D25: cada respuesta trae el student_id de su entrega; no incluye el intento. "
                    + "HU123: con include_graded=true trae tambien las ya corregidas de los contenidos que siguen con "
                    + "pendientes, en su lugar y con current_score y teacher_feedback. Con page o size la respuesta va "
                    + "paginada." + QUEUE_SCOPE)
    @ApiResponses(value = {
            @ApiResponse(responseCode = CODE_200, description = "La cola, posiblemente vacia: la lista entera, o una "
                    + "pagina si se pidio page o size",
                    content = @Content(schema = @Schema(oneOf = {PendingCorrectionResponse[].class,
                            PageResponseDto.class}))),
            @ApiResponse(responseCode = CODE_400, description = "Paginacion invalida",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CODE_401, description = MISSING_IDENTITY,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CODE_403, description = QUEUE_FORBIDDEN,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @GetMapping("/pending")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.CORRECTION_READ,
            legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR, Permissions.ADMIN})
    public ResponseEntity<Object> pending(
            @AuthenticationPrincipal final GatewayPrincipal teacher,
            @Parameter(description = QUEUE_COHORT_ID) @RequestParam(required = false) final UUID cohortId,
            @Parameter(description = "HU123: si trae tambien las respuestas ya corregidas, con su nota y su devolucion")
            @RequestParam(name = "include_graded", defaultValue = "false") final boolean includeGraded,
            @Parameter(description = OptionalPaging.PAGE_DOC) @RequestParam(required = false) final Integer page,
            @Parameter(description = OptionalPaging.SIZE_DOC) @RequestParam(required = false) final Integer size) {
        return ResponseEntity.ok(OptionalPaging.listOrPage(includeGraded
                ? gradedQueue.pendingWithGraded(organizations.callerOrganization(teacher), teacher.id(), cohortId)
                : corrections.pending(organizations.callerOrganization(teacher), teacher.id(), cohortId), page, size));
    }

    /**
     * Cuantas respuestas esperan nota en cada contenido del profesor, para priorizar.
     *
     * @param teacher quien llama, armado por el filtro de identidad
     * @param cohortId curso opcional
     * @return 200 con un conteo por contenido con pendientes
     */
    @Operation(
            summary = "Pendientes de correccion por contenido",
            description = "Cuenta las respuestas abiertas que esperan nota en cada contenido del profesor que llama, "
                    + "el que mas espera primero (HU36, extra)." + QUEUE_SCOPE)
    @ApiResponses(value = {
            @ApiResponse(responseCode = CODE_200, description = "Un conteo por contenido con pendientes",
                    content = @Content(array = @ArraySchema(schema = @Schema(implementation = PendingByContentResponse.class)))),
            @ApiResponse(responseCode = CODE_401, description = MISSING_IDENTITY,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CODE_403, description = QUEUE_FORBIDDEN,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @GetMapping("/pending/count")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.CORRECTION_READ,
            legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR, Permissions.ADMIN})
    public ResponseEntity<List<PendingByContentResponse>> pendingByContent(
            @AuthenticationPrincipal final GatewayPrincipal teacher,
            @Parameter(description = QUEUE_COHORT_ID) @RequestParam(required = false) final UUID cohortId) {
        return ResponseEntity.ok(corrections.pendingByContent(organizations.callerOrganization(teacher), teacher.id(), cohortId));
    }

    /**
     * Asienta la nota de una abierta (HU36-CA2) o rectifica una corta (decision del usuario 2026-10-25).
     * Si era la ultima abierta de la entrega,
     * se calcula la nota del desafio.
     *
     * @param teacher quien llama, armado por el filtro de identidad
     * @param id      la respuesta a corregir
     * @param request la nota
     * @return 200 con la nota asentada
     */
    @Operation(
            summary = "Corregir una respuesta abierta o rectificar una respuesta corta",
            description = "Asienta o modifica la nota de la respuesta y, si era la ultima abierta de la entrega, calcula la nota "
                    + "del desafio y emite CHALLENGE_CORRECTED (HU36-CA2). Solo el profesor del contenido "
                    + "puede corregir (CA3). El motivo de una modificacion es opcional (D-J): si falta, la rectificacion que "
                    + "va al motor lleva un texto estandar; mas de 2000 caracteres da 400. "
                    + "Si ya vencio el plazo de correccion de la entrega da 409 con "
                    + "THEORY_CORRECTION_DEADLINE_PASSED y no se asienta nada (HU82); conserva el mensaje anterior. "
                    + "Tambien rectifica SHORT_ANSWER: "
                    + "el tipo se conserva y el puntaje docente queda fijado frente al recalculo HU53 "
                    + "(decision del usuario 2026-10-25).")
    @ApiResponses(value = {
            @ApiResponse(responseCode = CODE_200, description = "Nota asentada",
                    content = @Content(schema = @Schema(implementation = SettledCorrectionResponse.class))),
            @ApiResponse(responseCode = CODE_400, description = "La nota esta fuera de rango o no cumple el contrato",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CODE_401, description = MISSING_IDENTITY,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CODE_403, description = "Quien llama no es profesor, o la respuesta es de un "
                    + "contenido ajeno; en ese caso no se modifica nada (CA3)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CODE_404, description = "No existe la respuesta",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CODE_409, description = "La respuesta ya esta corregida, vencio el plazo de "
                    + "correccion (HU82), o queda un criterio incompatible (HU53: THEORY_RECALCULATION_MANUAL_REVIEW_REQUIRED, "
                    + "params.contentItemIds identifica las preguntas que requieren revision)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PostMapping(value = "/{id}", consumes = JSON)
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.CORRECTION_WRITE, legacyRoles = Permissions.PROFESSOR)
    public ResponseEntity<SettledCorrectionResponse> settle(
            @AuthenticationPrincipal final GatewayPrincipal teacher,
            @PathVariable final UUID id,
            @Valid @RequestBody final SettleCorrectionRequest request) {
        organizations.requireCorrection(teacher, id);
        return ResponseEntity.ok(corrections.settle(teacher.id(), id, request.points(), request.reason(),
                request.teacherFeedback()));
    }

    /**
     * Acepta la sugerencia del Tema 07 para una respuesta abierta (HU91-CA2): asienta el puntaje sugerido.
     *
     * @param teacher quien llama, armado por el filtro de identidad
     * @param id      la respuesta a corregir
     * @param request HU121: la devolucion opcional que ve el alumno
     * @return 200 con la nota asentada
     */
    @Operation(
            summary = "Aceptar la sugerencia de correccion",
            description = "Asienta el puntaje que sugiere el Tema 07: el completo de la pregunta si la sugerencia es "
                    + "correcta, 0 si no (HU91-CA2). La decision queda en el historial con el autor y la sugerencia "
                    + "original. Solo para una respuesta todavia sin nota; para otro puntaje se usa la correccion "
                    + "comun. Mismas reglas que corregir: solo el profesor del contenido y dentro del plazo (HU82). "
                    + "El cuerpo es opcional: teacher_feedback es la devolucion que ve el alumno; si no viene, ve la "
                    + "justificacion de la IA. Si la sugerencia fue ai_outcome APPLIED, la pregunta queda marcada como "
                    + "corregida con ayuda de IA (ai_assisted).")
    @ApiResponses(value = {
            @ApiResponse(responseCode = CODE_200, description = "Puntaje sugerido asentado",
                    content = @Content(schema = @Schema(implementation = SettledCorrectionResponse.class))),
            @ApiResponse(responseCode = CODE_400, description = "La devolucion supera los 2000 caracteres",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CODE_401, description = MISSING_IDENTITY,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CODE_403, description = "Quien llama no es profesor, o la respuesta es de un "
                    + "contenido ajeno; no se modifica nada",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CODE_404, description = "No existe la respuesta",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CODE_409, description = "La respuesta no tiene sugerencia, ya tiene nota o "
                    + "vencio el plazo de correccion (THEORY_CORRECTION_DEADLINE_PASSED)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PostMapping("/{id}/accept-suggestion")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.CORRECTION_WRITE, legacyRoles = Permissions.PROFESSOR)
    public ResponseEntity<SettledCorrectionResponse> acceptSuggestion(
            @AuthenticationPrincipal final GatewayPrincipal teacher,
            @PathVariable final UUID id,
            @Valid @RequestBody(required = false) final AcceptSuggestionRequest request) {
        organizations.requireCorrection(teacher, id);
        return ResponseEntity.ok(corrections.acceptSuggestion(teacher.id(), id,
                request == null ? null : request.teacherFeedback()));
    }

    /**
     * Re-analisis - Pide a la IA un nuevo analisis de la sugerencia de una respuesta abierta, con una aclaracion
     * opcional. Es asincrono: el pedido queda registrado y la cola trae el resultado cuando llega.
     *
     * @param teacher quien llama, armado por el filtro de identidad
     * @param id      la respuesta de la cola
     * @param request la aclaracion opcional para la IA
     * @return 202 con el re-analisis en {@code REQUESTED}
     */
    @Operation(
            summary = "Pedir un nuevo analisis de la sugerencia de la IA",
            description = "Registra el pedido y responde enseguida; el analisis lo hace un barrido en segundo plano y "
                    + "la cola muestra su estado en reanalysis. La sugerencia anterior se sigue mostrando y solo se "
                    + "reemplaza si la IA corrige de verdad (ai_outcome APPLIED); si falla, queda la anterior. "
                    + "teacher_context es opcional, hasta 1000 caracteres despues de recortar: orienta a la IA, no la "
                    + "ve el alumno y no vuelve en ninguna respuesta. Mismas reglas que aceptar la sugerencia: solo el "
                    + "profesor del contenido, con la respuesta sin nota y dentro del plazo. Ademas la respuesta no "
                    + "tiene que haber pasado a la IA (HU96), la pregunta tiene que tener ai_correction, la sugerencia "
                    + "vigente tiene que haber pasado por la IA (ai_outcome APPLIED o UNAVAILABLE) y hay un tope de "
                    + "re-analisis por respuesta. Un re-analisis en el que el Tema 07 no aplico IA no descuenta del "
                    + "tope.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = CODE_202, description = "Pedido registrado; el re-analisis queda en REQUESTED",
                    content = @Content(schema = @Schema(implementation = ReanalysisResponse.class))),
            @ApiResponse(responseCode = CODE_400, description = "teacher_context supera los 1000 caracteres",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CODE_401, description = MISSING_IDENTITY,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CODE_403, description = "Quien llama no es profesor; no se modifica nada",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CODE_404, description = "No existe la respuesta, o es de un contenido ajeno",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CODE_409, description = "La respuesta ya tiene nota (CONFLICT), vencio el "
                    + "plazo de correccion (THEORY_CORRECTION_DEADLINE_PASSED), no admite re-analisis porque paso a "
                    + "la IA, la pregunta no tiene ai_correction, la sugerencia original no esta o no paso por la IA "
                    + "(THEORY_REANALYSIS_NOT_AVAILABLE, params.reason), ya hay uno en curso "
                    + "(THEORY_REANALYSIS_IN_PROGRESS) o se llego al tope (THEORY_REANALYSIS_LIMIT_REACHED, params.max)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PostMapping("/{id}/reanalyze")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.CORRECTION_WRITE, legacyRoles = Permissions.PROFESSOR)
    public ResponseEntity<ReanalysisResponse> reanalyze(
            @AuthenticationPrincipal final GatewayPrincipal teacher,
            @PathVariable final UUID id,
            @Valid @RequestBody(required = false) final ReanalyzeRequest request) {
        organizations.requireCorrection(teacher, id);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(reanalyses.request(teacher.id(), id,
                request == null ? null : request.teacherContext()));
    }

    /**
     * Consulta el historial auditado e inmutable de una correccion manual (HU34-CA1, CA3, Task #4797).
     *
     * @param principal quien llama, armado por el filtro de identidad
     * @param id        la correccion manual a consultar
     * @return 200 con el historial cronologico
     */
    @Operation(
            summary = "Historial auditado de una correccion manual",
            description = "Devuelve el historial inmutable de cambios de nota con fecha, profesor y motivo "
                    + "ordenado cronologicamente (HU34-CA1, CA3, Task #4797). Solo el profesor del contenido "
                    + "o un ADMIN pueden consultarlo.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = CODE_200, description = "Historial ordenado cronologicamente",
                    content = @Content(array = @ArraySchema(
                            schema = @Schema(implementation = CorrectionHistoryResponse.class)))),
            @ApiResponse(responseCode = CODE_401, description = MISSING_IDENTITY,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CODE_403, description = "Quien llama no es profesor/admin o es de un contenido ajeno",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CODE_404, description = NO_CORRECTION,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @GetMapping("/{id}/history")
    @PreAuthorize(Permissions.PERSON)
    public ResponseEntity<List<CorrectionHistoryResponse>> correctionHistory(
            @AuthenticationPrincipal final GatewayPrincipal principal,
            @PathVariable final UUID id) {
        final boolean audit = auditsCorrections();
        // HU112: an ADMIN audits any correction of their own organization, never one of another.
        organizations.requireCorrection(principal, id);
        return ResponseEntity.ok(corrections.history(principal.id(), audit, id));
    }

    /**
     * HU54 - Los cambios de la nota del desafio de la entrega de esta correccion.
     *
     * @param principal quien llama, armado por el filtro de identidad
     * @param id        la correccion manual por la que se llega a la entrega
     * @return 200 con las rectificaciones, de la mas vieja a la mas nueva
     */
    @Operation(
            summary = "Rectificaciones de la nota del desafio",
            description = "Devuelve los cambios de la nota de la entrega entera despues de que el motor la recibio, "
                    + "con revision, notas, motivo, quien lo origino y cuando (HU54). El cambio de cada pregunta esta "
                    + "en /history. Vacio si la nota nunca cambio. Solo el profesor del contenido o un ADMIN.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = CODE_200, description = "Rectificaciones ordenadas por revision",
                    content = @Content(array = @ArraySchema(
                            schema = @Schema(implementation = GradeRectificationResponse.class)))),
            @ApiResponse(responseCode = CODE_401, description = MISSING_IDENTITY,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CODE_403, description = "Quien llama no es profesor/admin o es de un contenido ajeno",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CODE_404, description = NO_CORRECTION,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @GetMapping("/{id}/rectifications")
    @PreAuthorize(Permissions.PERSON)
    public ResponseEntity<List<GradeRectificationResponse>> rectifications(
            @AuthenticationPrincipal final GatewayPrincipal principal,
            @PathVariable final UUID id) {
        final boolean audit = auditsCorrections();
        organizations.requireCorrection(principal, id);
        return ResponseEntity.ok(corrections.rectifications(principal.id(), audit, id));
    }

    /**
     * HU112 - Whether the caller audits the organization's corrections ({@code correction.audit}, legacy ADMIN);
     * otherwise it must at least read its own ({@code correction.read}, legacy PROFESSOR), or it gets 403.
     * The service keeps the author rule for the non-auditor.
     *
     * @return {@code true} for an auditor
     */
    private boolean auditsCorrections() {
        final boolean audit = permissions.holds(Permissions.CORRECTION_AUDIT, Permissions.ADMIN);
        permissions.requireAuditOr(audit, Permissions.CORRECTION_READ, Permissions.PROFESSOR, Permissions.GESTOR);
        return audit;
    }

}
