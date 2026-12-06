package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.security.Permissions;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.attempts.AttemptCorrectionResponse;
import ar.edu.utn.frc.tup.p4.dtos.attempts.AttemptFinalizedResponse;
import ar.edu.utn.frc.tup.p4.dtos.attempts.AttemptProvisioningStatusResponse;
import ar.edu.utn.frc.tup.p4.dtos.attempts.AttemptResultResponse;
import ar.edu.utn.frc.tup.p4.dtos.attempts.AttemptReviewResponse;
import ar.edu.utn.frc.tup.p4.dtos.attempts.AttemptStartedResponse;
import ar.edu.utn.frc.tup.p4.dtos.attempts.TeacherAttemptReviewResponse;
import ar.edu.utn.frc.tup.p4.dtos.attempts.StartAttemptRequest;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.contents.StudentContentResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.AdjustTotalGradeRequest;
import ar.edu.utn.frc.tup.p4.dtos.corrections.AdjustedTotalGradeResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.ResolveTotalGradeConflictRequest;
import ar.edu.utn.frc.tup.p4.security.EngineCallerGuard;
import ar.edu.utn.frc.tup.p4.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.security.OrganizationGuard;
import ar.edu.utn.frc.tup.p4.security.ServiceScopes;
import ar.edu.utn.frc.tup.p4.services.AttemptReviewService;
import ar.edu.utn.frc.tup.p4.services.AttemptService;
import ar.edu.utn.frc.tup.p4.services.ContentReader;
import ar.edu.utn.frc.tup.p4.services.EvaluationService;
import ar.edu.utn.frc.tup.p4.services.ManualTotalConflictService;
import ar.edu.utn.frc.tup.p4.services.TeacherAttemptReviewService;
import ar.edu.utn.frc.tup.p4.services.TotalGradeAdjustmentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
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

import java.util.UUID;

/**
 * HU65 y HU68: el intento teorico, con las mismas rutas que el G05.
 *
 * <p>El motor lo abre ({@code POST /attempts}) y consulta si se entrego; el alumno
 * dueno lo lee, lo entrega y ve su nota. El borrador sigue en {@link DraftController}.</p>
 */
@RestController
@RequiredArgsConstructor
@RequestMapping(value = "${app.paths.attempts}", produces = "application/json")
public class AttemptController {

    /** Codigos y textos que repiten las anotaciones de la documentacion. */
    private static final String OK = "200";
    /** Rol o dueno equivocado. */
    private static final String FORBIDDEN = "403";
    /** Intento o desafio inexistente. */
    private static final String NOT_FOUND = "404";
    /** El intento no existe. */
    private static final String NO_ATTEMPT = "No existe el intento (code THEORY_ATTEMPT_NOT_FOUND)";

    /** Issue #189: el 404 de las lecturas del motor que solo significa que el intento no existe. */
    private static final String ATTEMPT_MISSING = "Solo si el intento no existe en este servicio o es de otra "
            + "organizacion: code THEORY_ATTEMPT_NOT_FOUND";
    /** The OpenAPI type for an organization UUID query parameter. */
    private static final String ORGANIZATION_SCHEMA_TYPE = "string";
    /** The OpenAPI format for an organization UUID query parameter. */
    private static final String ORGANIZATION_SCHEMA_FORMAT = "uuid";

    /** Conflicto con el estado del intento. */
    private static final String CONFLICT = "409";

    /** HU79 CA6: el mago se resuelve solo de a una pregunta, por sus propias rutas. */
    private static final String WIZARD_SEQUENTIAL_ONLY = "HU79: el intento es de un cuestionario del mago, que se "
            + "resuelve de a una pregunta por /wizard/current y /wizard/answers ('quiz_mode: attempt.wizard.sequential_only')";
    /** Otro servicio, o un usuario. */
    private static final String FORBIDDEN_ENGINE = "Quien llama no es el motor";
    /** Las rutas del alumno: un usuario con el rol STUDENT. */
    private static final String STUDENT_ONLY = "hasRole('STUDENT') and principal.user";
    /** D22: solo el profesor autor puede revisar entregas del contenido. */
    private static final String PROFESSOR_ONLY = "hasRole('PROFESSOR') and principal.user";
    /** Las lecturas del alumno no se cachean: cambian con la correccion. */
    private static final String NO_STORE = "no-store";
    /** Existing Engine service contract for attempt creation and recovery routes. */
    private static final String SERVICE_CORRECTION = "hasRole('MS') and hasAuthority('"
            + ServiceScopes.CORRECTION_REQUEST + "')";

    /** Apertura del intento. */
    private final AttemptService attempts;

    /** HU74: la revision de las respuestas del alumno. */
    private final AttemptReviewService reviews;

    /** D22: la vista docente del intento entregado. */
    private final TeacherAttemptReviewService teacherReviews;

    /** Entrega, nota y respaldo. */
    private final EvaluationService evaluations;

    /** Vista del alumno sin claves (HU15). */
    private final ContentReader reader;

    /** CI-78: solo el motor abre intentos. */
    private final EngineCallerGuard engine;

    /** D-H: el profesor fija la nota total de un intento entregado. */
    private final TotalGradeAdjustmentService totalAdjustments;

    /** O-6: decision docente sobre una nota total manual en conflicto, por intento. */
    private final ManualTotalConflictService totalConflicts;
    /** HU112: the organization of every resource named by id. */
    private final OrganizationGuard organizations;

    /**
     * HU65 CA1: el motor abre el intento.
     *
     * @param organizationId HU112: optional query assertion against the gateway organization context
     * @param caller  el servicio que llama
     * @param request intento, desafio y alumno
     * @return 201 con el intento abierto
     */
    @PostMapping
    @PreAuthorize(SERVICE_CORRECTION)
    @RequirePermission(value = Permissions.ATTEMPT_WRITE, serviceScopes = ServiceScopes.CORRECTION_REQUEST)
    @Operation(summary = "Abrir un intento teorico (lo llama el motor)",
            description = "Abre un intento teorico para un alumno y desafio. Conforme a HU17 (RF-REC-04 y RF-REC-06), "
                    + "no hay tope de intentos por alumno y desafio (el limite de RF-DES-07 no aplica a recuperacion de vidas).")
    @ApiResponse(responseCode = "201", description = "Intento abierto")
    @ApiResponse(responseCode = OK, description = "Reintento con los mismos datos: el intento ya estaba abierto")
    @ApiResponse(responseCode = FORBIDDEN, description = FORBIDDEN_ENGINE,
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = NOT_FOUND, description = "Falta una organizacion valida o el desafio no tiene contenido",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = CONFLICT, description = "El intento existe con otros datos, o ya se cerro",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = "422", description = "No se pudo sortear una pregunta calculada del contenido",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    public ResponseEntity<AttemptStartedResponse> start(@AuthenticationPrincipal final GatewayPrincipal caller,
                                                        @Parameter(name = OrganizationGuard.ORGANIZATION_PARAM,
                                                                required = false,
                                                                description = "Organización del desafío",
                                                                schema = @Schema(type = ORGANIZATION_SCHEMA_TYPE,
                                                                        format = ORGANIZATION_SCHEMA_FORMAT))
                                                        @RequestParam(name = OrganizationGuard.ORGANIZATION_PARAM,
                                                                required = false)
                                                        final String organizationId,
                                                        @Valid @RequestBody final StartAttemptRequest request) {
        engine.requireEngine(caller);
        final UUID assertedOrganization = organizations.requireOrganization(caller, organizationId,
                OrganizationGuard.NO_CHALLENGE_CONTENT);
        organizations.requireAssertedChallenge(assertedOrganization, request.theoreticalChallengeId());
        attempts.requireAudienceForNewAttempt(request);
        final AttemptService.Opening opening = attempts.start(request);
        return ResponseEntity.status(opening.created() ? HttpStatus.CREATED : HttpStatus.OK).body(opening.attempt());
    }

    /**
     * HU65: el motor confirma la apertura si se le corto la respuesta, como en el G05.
     *
     * @param organizationId HU112: optional query assertion against the gateway organization context
     * @param caller    el servicio que llama
     * @param attemptId el intento
     * @return el intento abierto
     */
    @GetMapping("/{attemptId}/provisioning-status")
    @PreAuthorize(SERVICE_CORRECTION)
    @RequirePermission(value = Permissions.ATTEMPT_READ, serviceScopes = ServiceScopes.CORRECTION_REQUEST)
    @Operation(summary = "Confirmar que el intento quedo abierto (lo llama el motor)")
    @ApiResponse(responseCode = OK, description = "El intento esta abierto")
    @ApiResponse(responseCode = FORBIDDEN, description = FORBIDDEN_ENGINE,
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = NOT_FOUND, description = NO_ATTEMPT,
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    public ResponseEntity<AttemptProvisioningStatusResponse> provisioningStatus(
            @AuthenticationPrincipal final GatewayPrincipal caller, @PathVariable final UUID attemptId,
            @Parameter(name = OrganizationGuard.ORGANIZATION_PARAM, required = false,
                    description = "Organización del intento",
                    schema = @Schema(type = ORGANIZATION_SCHEMA_TYPE, format = ORGANIZATION_SCHEMA_FORMAT))
            @RequestParam(name = OrganizationGuard.ORGANIZATION_PARAM, required = false)
            final String organizationId) {
        engine.requireEngine(caller);
        organizations.requireAssertedAttempt(organizations.requireOrganization(caller, organizationId,
                OrganizationGuard.NO_ATTEMPT), attemptId);
        return ResponseEntity.ok(attempts.provisioningStatus(attemptId));
    }

    /**
     * HU65/HU61: el alumno lee las preguntas de su intento, sin claves, con su borrador.
     *
     * @param student   el alumno del gateway
     * @param attemptId el intento
     * @return la vista del alumno, sin cache
     */
    @GetMapping("/{attemptId}/student-view")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ATTEMPT_READ, legacyRoles = Permissions.STUDENT)
    @Operation(summary = "Leer las preguntas del intento propio sin la clave de correccion")
    @ApiResponse(responseCode = OK, description = "Preguntas y borrador propios")
    @ApiResponse(responseCode = FORBIDDEN, description = "El intento es de otro alumno",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = NOT_FOUND, description = NO_ATTEMPT,
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = CONFLICT, description = WIZARD_SEQUENTIAL_ONLY,
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    public ResponseEntity<StudentContentResponse> studentView(@AuthenticationPrincipal final GatewayPrincipal student,
                                                              @PathVariable final UUID attemptId) {
        organizations.requireAttempt(student, attemptId);
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, NO_STORE)
                .body(reader.studentView(student.id(), attemptId));
    }

    /**
     * HU65 CA3-CA5: el alumno entrega; idempotente.
     *
     * @param student   el alumno del gateway
     * @param attemptId el intento
     * @return el intento entregado, con la nota si se corrige sola
     */
    @PostMapping("/{attemptId}/submit")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ATTEMPT_WRITE, legacyRoles = Permissions.STUDENT)
    @Operation(summary = "Entregar el intento propio",
            description = "Devuelve lo mismo que 'result'. HU74: 'items' viaja vacio salvo que el intento este "
                    + "GRADED y el Motor diga que su correccion ya es visible (correction_release del desafio); "
                    + "'grade' queda como esta. Una segunda entrega vuelve a aplicar la regla.")
    @ApiResponse(responseCode = OK, description = "Intento entregado; una segunda entrega devuelve lo mismo")
    @ApiResponse(responseCode = FORBIDDEN, description = "El intento es de otro alumno",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = NOT_FOUND, description = NO_ATTEMPT,
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = CONFLICT, description = WIZARD_SEQUENTIAL_ONLY,
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    public ResponseEntity<AttemptResultResponse> submit(@AuthenticationPrincipal final GatewayPrincipal student,
                                                        @PathVariable final UUID attemptId) {
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, NO_STORE)
                .body(submitOwn(student, attemptId));
    }

    /**
     * HU62: el alumno ve si entrego y su nota.
     *
     * @param student   el alumno del gateway
     * @param attemptId el intento
     * @return el estado del intento
     */
    @GetMapping("/{attemptId}/result")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ATTEMPT_READ, legacyRoles = Permissions.STUDENT)
    @Operation(summary = "Ver el estado y la nota del intento propio",
            description = "La nota y los puntajes salen siempre sobre 100. 'grade_scale' (HU71) dice en que escala "
                    + "mostrarlos: con 10, el front divide por 10 y redondea a 2 decimales (87,55 se ve 8,76). "
                    + "HU74: 'items' (el puntaje de cada pregunta) viaja vacio salvo que el intento este GRADED y "
                    + "el Motor diga que su correccion ya es visible (correction_release del desafio: ON_PASS, "
                    + "AFTER_NODE_CLOSE o NEVER); si no, o si el Motor no responde, 'grade' queda como esta y "
                    + "'items' vacio. Lo mismo vale para la respuesta de 'submit'.")
    @ApiResponse(responseCode = OK, description = "HU33: PENDING viaja como UNDER_REVIEW; FINAL como GRADED. "
            + "HU30-CA2: UNDER_REVIEW con grade null es una respuesta normal, no un error",
            content = @Content(schema = @Schema(implementation = AttemptResultResponse.class), examples = {
                    @io.swagger.v3.oas.annotations.media.ExampleObject(name = "PENDING", value = """
                            {"attempt_id":"3fa85f64-5717-4562-b3fc-2c963f66afa6","status":"UNDER_REVIEW",
                             "submitted":true,"correction":"DEFERRED","grade":null,"grade_scale":100,
                             "submitted_at":"2026-10-03T14:00:00Z","items":[
                             {"item_version_id":1,"points_obtained":60.00,"points_possible":60.00},
                             {"item_version_id":2,"points_obtained":null,"points_possible":40.00}]}
                            """),
                    @io.swagger.v3.oas.annotations.media.ExampleObject(name = "FINAL", value = """
                            {"attempt_id":"3fa85f64-5717-4562-b3fc-2c963f66afa6","status":"GRADED",
                             "submitted":true,"correction":"DEFERRED","grade":90.00,"grade_scale":100,
                             "submitted_at":"2026-10-03T14:00:00Z","items":[
                             {"item_version_id":1,"points_obtained":60.00,"points_possible":60.00},
                             {"item_version_id":2,"points_obtained":30.00,"points_possible":40.00}]}
                            """)
            }))
    @ApiResponse(responseCode = FORBIDDEN, description = "El intento es de otro alumno",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = NOT_FOUND, description = NO_ATTEMPT,
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    public ResponseEntity<AttemptResultResponse> result(@AuthenticationPrincipal final GatewayPrincipal student,
                                                        @PathVariable final UUID attemptId) {
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, NO_STORE)
                .body(resultOf(student, attemptId));
    }


    /**
     * HU74 (tarea #8195): el alumno revisa sus respuestas de un intento ya entregado.
     *
     * @param student   el alumno del gateway
     * @param attemptId el intento
     * @return las preguntas con su respuesta, su puntaje y, con el intento corregido, la clave
     */
    @GetMapping("/{attemptId}/review")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ATTEMPT_READ, legacyRoles = Permissions.STUDENT)
    @Operation(summary = "Revisar las respuestas del intento propio ya entregado",
            description = "HU74. Por pregunta: la respuesta del alumno (student_response) y, solo con "
                    + "correction_visible, el puntaje, el estado (outcome), la clave (correct_answer, grading_* y, "
                    + "en CLOZE, blanks) y la devolucion. La correccion se libera solo si el intento esta GRADED y "
                    + "el Motor dice que, con la liberacion del desafio (correction_release), la de ese intento ya "
                    + "es visible; si no, o con el Motor caido, se retiene y la revision carga igual. "
                    + "submitted_answers_visible es false solo con NEVER. Una abierta nunca trae su criterio. Los "
                    + "puntajes salen sobre 100; grade_scale dice la escala.")
    @ApiResponse(responseCode = OK, description = "Revision del intento entregado")
    @ApiResponse(responseCode = FORBIDDEN, description = "El intento es de otro alumno, o quien llama no es alumno",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = NOT_FOUND, description = NO_ATTEMPT,
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = CONFLICT, description = "El intento todavia no se entrego: no hay nada que revisar",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    public ResponseEntity<AttemptReviewResponse> review(@AuthenticationPrincipal final GatewayPrincipal student,
                                                        @PathVariable final UUID attemptId) {
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, NO_STORE)
                .body(reviewOf(student, attemptId));
    }

    /**
     * D22 - El profesor autor revisa las respuestas de un intento entregado con nota, historial y alertas.
     * @param teacher profesor del gateway
     * @param attemptId intento entregado
     * @return revision docente sin almacenamiento intermedio
     */
    @GetMapping("/{attemptId}/teacher-review")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.CORRECTION_READ,
            legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR, Permissions.ADMIN})
    @CoursesUnavailableResponse
    @Operation(summary = "Revisar un intento entregado del contenido del curso",
            description = "Muestra respuestas, puntajes y clave a quien ve el curso del contenido, junto a la nota vigente, "
                    + "rectificaciones y alertas de integridad. La marca de ajuste manual refleja la ultima revision.")
    @ApiResponse(responseCode = OK, description = "Revision docente del intento",
            content = @Content(schema = @Schema(implementation = TeacherAttemptReviewResponse.class)))
    @ApiResponse(responseCode = FORBIDDEN, description = "No es profesor o el contenido es ajeno",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = NOT_FOUND, description = "Intento entregado o contenido inexistente",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    public ResponseEntity<TeacherAttemptReviewResponse> teacherReview(
            @AuthenticationPrincipal final GatewayPrincipal teacher, @PathVariable final UUID attemptId) {
        organizations.requireAttempt(teacher, attemptId);
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, NO_STORE)
                .body(teacherReviews.teacherReview(teacher.organizationId(), teacher.id(), attemptId));
    }

    /**
     * D-H: el profesor autor fija la nota total de un intento entregado. Va por el intento y no por una
     * correccion, asi que sirve tambien para un intento 100 % autocorregido, que no tiene filas en la cola.
     *
     * @param teacher   profesor del gateway
     * @param attemptId intento entregado de un contenido propio
     * @param request   la nota total en la escala del cuestionario y el motivo opcional
     * @return 200 con la nota vigente
     */
    @PostMapping("/{attemptId}/teacher-total-grade")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.CORRECTION_WRITE, legacyRoles = Permissions.PROFESSOR)
    @CoursesUnavailableResponse
    @Operation(summary = "Ajustar la nota total de un intento entregado del contenido propio",
            description = "El profesor fija la nota total del intento en la escala del cuestionario, sin tocar el puntaje "
                    + "de cada pregunta. Es una rectificacion mas (origen TOTAL_ADJUSTMENT) y viaja al motor igual que las "
                    + "demas. Funciona tambien con un intento 100 % autocorregido. El motivo es opcional (D-J).")
    @ApiResponse(responseCode = OK, description = "Nota ajustada, o sin cambio si ya era esa",
            content = @Content(schema = @Schema(implementation = AdjustedTotalGradeResponse.class)))
    @ApiResponse(responseCode = "400", description = "La nota esta fuera de la escala o no cumple el contrato",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = FORBIDDEN, description = "No es profesor, o el contenido es ajeno",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = NOT_FOUND, description = "No existe el intento entregado o su contenido",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = CONFLICT, description = "El motor todavia no tiene nota para el intento",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    public ResponseEntity<AdjustedTotalGradeResponse> adjustTotalGrade(
            @AuthenticationPrincipal final GatewayPrincipal teacher,
            @PathVariable final UUID attemptId,
            @Valid @RequestBody final AdjustTotalGradeRequest request) {
        organizations.requireAttempt(teacher, attemptId);
        return ResponseEntity.ok(totalAdjustments.adjustForAttempt(teacher.organizationId(), teacher.id(), attemptId,
                request.grade(), request.reason()));
    }

    /**
     * O-6: el profesor autor decide ante un recalculo que encontro una nota total manual. Va por el intento, asi que
     * sirve tambien para un intento 100 % autocorregido, que no tiene filas en la cola manual.
     *
     * @param teacher   profesor del gateway
     * @param attemptId intento entregado de un contenido propio, el attempt_id de la lista de conflictos
     * @param request   la eleccion: KEEP_MANUAL o USE_CALCULATED
     * @return 200 con la nota vigente tras la decision
     */
    @PostMapping("/{attemptId}/total-grade-conflict")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.CORRECTION_WRITE, legacyRoles = Permissions.PROFESSOR)
    @CoursesUnavailableResponse
    @Operation(summary = "Resolver conflicto de nota total manual de un intento",
            description = "KEEP_MANUAL conserva la nota sin publicar un evento; USE_CALCULATED rectifica por HU54 "
                    + "desde la ultima nota enviada al Motor. Solo el profesor del contenido.")
    @ApiResponse(responseCode = OK, description = "Nota vigente tras la decision",
            content = @Content(schema = @Schema(implementation = AdjustedTotalGradeResponse.class)))
    @ApiResponse(responseCode = "400", description = "Eleccion invalida",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = FORBIDDEN, description = "No es profesor, o el contenido es ajeno",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = NOT_FOUND, description = "No existe el intento entregado o su contenido",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = CONFLICT, description = "No hay conflicto vigente o quedo desactualizado",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    public ResponseEntity<AdjustedTotalGradeResponse> resolveTotalGradeConflict(
            @AuthenticationPrincipal final GatewayPrincipal teacher,
            @PathVariable final UUID attemptId,
            @Valid @RequestBody final ResolveTotalGradeConflictRequest request) {
        organizations.requireAttempt(teacher, attemptId);
        return ResponseEntity.ok(totalConflicts.resolve(teacher.organizationId(), teacher.id(), attemptId,
                request.choice()));
    }

    /**
     * HU68 CA2: respaldo del motor si se perdio {@code ATTEMPT_FINALIZED}.
     *
     * @param organizationId HU112: optional query assertion against the gateway organization context
     * @param caller    el servicio que llama
     * @param attemptId el intento
     * @return si se entrego y cuando
     */
    @GetMapping("/{attemptId}/finalized")
    @PreAuthorize(SERVICE_CORRECTION)
    @RequirePermission(value = Permissions.ATTEMPT_READ, serviceScopes = ServiceScopes.CORRECTION_REQUEST)
    @Operation(summary = "Saber si el intento se entrego (respaldo del motor)",
            description = "Issue #189: un intento que existe y todavia no se entrego responde 200 con finalized false, "
                    + "nunca 404. El 404 es solo de un intento que no existe en este servicio (o es de otra "
                    + "organizacion) y lleva code THEORY_ATTEMPT_NOT_FOUND: el motor puede cerrarlo y liberar la vida.")
    @ApiResponse(responseCode = OK, description = "Estado de la entrega; finalized false si todavia no se entrego")
    @ApiResponse(responseCode = FORBIDDEN, description = FORBIDDEN_ENGINE,
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = NOT_FOUND, description = ATTEMPT_MISSING,
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    public ResponseEntity<AttemptFinalizedResponse> finalized(@AuthenticationPrincipal final GatewayPrincipal caller,
                                                              @PathVariable final UUID attemptId,
            @Parameter(name = OrganizationGuard.ORGANIZATION_PARAM, required = false,
                    description = "Organización del intento",
                    schema = @Schema(type = ORGANIZATION_SCHEMA_TYPE, format = ORGANIZATION_SCHEMA_FORMAT))
            @RequestParam(name = OrganizationGuard.ORGANIZATION_PARAM, required = false)
            final String organizationId) {
        engine.requireEngine(caller);
        organizations.requireAssertedAttempt(organizations.requireOrganization(caller, organizationId,
                OrganizationGuard.NO_ATTEMPT), attemptId);
        return ResponseEntity.ok(evaluations.finalized(attemptId));
    }

    /**
     * HU68: respaldo del motor si se perdio {@code CHALLENGE_CORRECTED}.
     *
     * @param organizationId HU112: optional query assertion against the gateway organization context
     * @param caller    el servicio que llama
     * @param attemptId el intento
     * @return la nota con el mismo status que el evento
     */
    @GetMapping("/{attemptId}/correction")
    @PreAuthorize(SERVICE_CORRECTION)
    @RequirePermission(value = Permissions.ATTEMPT_READ, serviceScopes = ServiceScopes.CORRECTION_REQUEST)
    @Operation(summary = "Leer la nota del intento (respaldo del motor)",
            description = "Los mismos campos que CHALLENGE_CORRECTED. 'quality' va siempre de 0 a 100 con 2 "
                    + "decimales, sea cual sea la escala del cuestionario (HU71): la escala no viaja al motor.")
    @ApiResponse(responseCode = OK, description = "El intento esta corregido")
    @ApiResponse(responseCode = FORBIDDEN, description = FORBIDDEN_ENGINE,
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = NOT_FOUND, description = "No existe el intento (code THEORY_ATTEMPT_NOT_FOUND, issue "
            + "#189) o todavia no tiene nota (code NOT_FOUND, 'el intento no tiene nota'). HU30-CA2: lo segundo es el "
            + "estado normal de un intento abierto o que espera la correccion de un profesor (PENDING); el motor lo "
            + "lee como 'todavia nada' y vuelve a preguntar o espera CHALLENGE_CORRECTED. No es una falla",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    public ResponseEntity<AttemptCorrectionResponse> correction(@AuthenticationPrincipal final GatewayPrincipal caller,
                                                                @PathVariable final UUID attemptId,
            @Parameter(name = OrganizationGuard.ORGANIZATION_PARAM, required = false,
                    description = "Organización del intento",
                    schema = @Schema(type = ORGANIZATION_SCHEMA_TYPE, format = ORGANIZATION_SCHEMA_FORMAT))
            @RequestParam(name = OrganizationGuard.ORGANIZATION_PARAM, required = false)
            final String organizationId) {
        engine.requireEngine(caller);
        organizations.requireAssertedAttempt(organizations.requireOrganization(caller, organizationId,
                OrganizationGuard.NO_ATTEMPT), attemptId);
        return ResponseEntity.ok(evaluations.correction(attemptId));
    }

    private AttemptResultResponse submitOwn(final GatewayPrincipal student, final UUID attemptId) {
        organizations.requireAttempt(student, attemptId);
        return evaluations.submit(student.id(), attemptId);
    }

    private AttemptResultResponse resultOf(final GatewayPrincipal student, final UUID attemptId) {
        organizations.requireAttempt(student, attemptId);
        return evaluations.result(student.id(), attemptId);
    }

    private AttemptReviewResponse reviewOf(final GatewayPrincipal student, final UUID attemptId) {
        organizations.requireAttempt(student, attemptId);
        return reviews.review(student.id(), attemptId);
    }
}
