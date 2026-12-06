package com.utn.tpi.roadmap.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.tpi.roadmap.common.security.RoadmapServiceScopes;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.common.security.ServiceIdentity;
import com.utn.tpi.roadmap.dtos.GateDtos.GateEnvelope;
import com.utn.tpi.roadmap.dtos.GateDtos.GateEvaluation;
import com.utn.tpi.roadmap.models.GateIntent;
import com.utn.tpi.roadmap.services.GateService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Gate consultado por el Motor de Desafíos antes de crear un intento.
 */
@RestController
@RequestMapping("${app.api.private-path}")
@RequiredArgsConstructor
@Tag(name = "Challenge eligibility")
@SuppressWarnings("PMD.CommentSize")
public class GateController {

    /** Cierre común de los ejemplos del envelope (desafío, tipo de intento, obligatoriedad y metadatos). */
    private static final String EXAMPLE_TAIL = "\"challenge_id\":\"3f2504e0-4f89-11d3-9a0c-0305e82c3301\","
            + "\"attempt_type\":\"NORMAL\",\"is_mandatory\":true,"
            + "\"course_cohort_id\":\"8c8b51c8-3b4d-4aeb-b86f-023fc6e7c12d\"},\"message\":null,\"success\":true,";

    /** Cierre de los ejemplos del alumno, que además traen la modalidad del desafío (#377). */
    private static final String STUDENT_EXAMPLE_TAIL = "\"challenge_id\":\"3f2504e0-4f89-11d3-9a0c-0305e82c3301\","
            + "\"attempt_type\":\"NORMAL\",\"is_mandatory\":true,"
            + "\"course_cohort_id\":\"8c8b51c8-3b4d-4aeb-b86f-023fc6e7c12d\","
            + "\"challenge_type\":\"PRACTICAL\"},\"message\":null,\"success\":true,";

    /** Evaluación funcional del gate. */
    private final GateService gateService;

    /**
     * Evalúa si un alumno puede iniciar el nodo. Único efecto: si el Motor (identidad de
     * servicio) recibe una aprobación, queda registrado que el alumno inició el nodo, lo
     * que congela la IA del nodo. La identidad técnica ya fue validada e inyectada por el
     * Gateway; el identificador del alumno es un dato funcional del path.
     * @param courseCohortId curso-cohorte consultado
     * @param studentId alumno consultado
     * @param nodeId nodo consultado
     * @param intent START (por defecto) registra el inicio; PREVIEW no
     * @param principal identidad autenticada por el Gateway
     * @return decisión del gate
     */
    @GetMapping("/courses/{courseId}/students/{studentId}/nodes/{nodeId}/eligibility")
    @RequirePermission(value = "roadmap.student-progress.read", serviceScopes = RoadmapServiceScopes.GATE_READ)
    @Operation(summary = "Evaluar elegibilidad para crear un intento",
            description = "Uso servicio-a-servicio. Requiere identidad técnica validada por el Gateway. "
                    + "No crea intentos ni modifica progreso. Con identidad de servicio, una aprobación sobre un nodo "
                    + "de desafío o examen registra (idempotente, sin afectar la respuesta) que el alumno inició el "
                    + "nodo y congela su IA. challenge_type viaja null: el Motor ya conoce la modalidad de su desafío.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Evaluación funcional completada",
                content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                        schema = @Schema(implementation = GateEnvelope.class), examples = {
                    @ExampleObject(name = "eligible", value =
                            "{\"data\":{\"eligible\":true,\"reason\":null,"
                                    + EXAMPLE_TAIL
                                    + "\"timestamp\":\"2026-09-26T18:00:00Z\"}"),
                    @ExampleObject(name = "blocked", value =
                            "{\"data\":{\"eligible\":false,\"reason\":\"no_lives\","
                                    + EXAMPLE_TAIL
                                    + "\"timestamp\":\"2026-09-26T18:00:00Z\"}"),
                    @ExampleObject(name = "originUnavailable",
                            summary = "Accounting, Courses o la consulta de vidas del Motor (#438) no responden (acta v1.4)",
                            value =
                            "{\"data\":{\"eligible\":false,\"reason\":\"origin_unavailable\","
                                    + EXAMPLE_TAIL
                                    + "\"timestamp\":\"2026-10-16T18:00:00Z\"}"),
                    @ExampleObject(name = "challengeUnavailable",
                            summary = "El Motor dio de baja el desafío del nodo (acta v1.5)", value =
                            "{\"data\":{\"eligible\":false,\"reason\":\"challenge_unavailable\","
                                    + EXAMPLE_TAIL
                                    + "\"timestamp\":\"2026-10-17T18:00:00Z\"}")
                })),
        @ApiResponse(responseCode = "401", description = "Falta identidad autenticada", content = @Content),
        @ApiResponse(responseCode = "403",
                description = "Principal no autorizado, nodo no disponible o unidad cuya sección Courses no encuentra",
                content = @Content),
        @ApiResponse(responseCode = "404",
                description = "Nodo inexistente en el curso, o Accounting no tiene la cuenta de vidas del "
                        + "alumno (código inventory.account-not-found)",
                content = @Content),
        @ApiResponse(responseCode = "502",
                description = "Accounting rechazó la consulta de vidas con un 4xx (DEC-015)",
                content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                        schema = @Schema(implementation = ProblemDetail.class)))
    })
    public GateEvaluation eligibility(
            @Parameter(description = "Identificador del curso-cohorte", required = true)
            @PathVariable("courseId") UUID courseCohortId,
            @Parameter(description = "Identificador funcional del alumno", required = true)
            @PathVariable UUID studentId,
            @Parameter(description = "Identificador del nodo", required = true)
            @PathVariable UUID nodeId,
            @Parameter(description = "START (default) o PREVIEW; solo START registra el inicio. "
                    + "Un valor desconocido se trata como PREVIEW", schema = @Schema(
                    allowableValues = {"START", "PREVIEW"}))
            @RequestParam(name = "intent", required = false) String intent,
            @Parameter(hidden = true) @AuthenticationPrincipal Object principal) {
        // Only the Engine's service identity, with intent START, records the start.
        boolean recordStart = principal instanceof ServiceIdentity && GateIntent.parse(intent) == GateIntent.START;
        return gateService.evaluateForMotor(courseCohortId, nodeId, studentId, recordStart);
    }

    /**
     * Pre-chequeo del alumno con su JWT (HU-48, T-31.5): la misma decisión
     * que recibe el Motor, para el alumno autenticado y nadie más.
     * @param courseCohortId curso-cohorte consultado
     * @param nodeId nodo consultado
     * @param studentId alumno autenticado por el Gateway
     * @return decisión del gate
     */
    @GetMapping("/courses/{courseId}/nodes/{nodeId}/eligibility")
    @RequirePermission(value = "roadmap.student-progress.read", legacyRoles = {"STUDENT"})
    @PreAuthorize(Roles.PERSONS_ONLY)
    @Operation(summary = "Consultar si el alumno autenticado puede entrar a un desafío",
            description = "Uso del alumno con su sesión (HU-48). Evalúa con el mismo GateService, vocabulario "
                    + "y orden que el gate servicio-a-servicio del Motor, solo para el alumno del token. "
                    + "No crea intentos ni modifica progreso. Suma challenge_type, la modalidad del desafío, que el "
                    + "gate del Motor no informa. Un origen caído responde 200 con "
                    + "reason=origin_unavailable y un desafío dado de baja, reason=challenge_unavailable.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Evaluación funcional completada",
                content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                        schema = @Schema(implementation = GateEnvelope.class), examples = {
                    @ExampleObject(name = "prerequisitePending", value =
                            "{\"data\":{\"eligible\":false,\"reason\":\"prerequisite_pending\","
                                    + STUDENT_EXAMPLE_TAIL
                                    + "\"timestamp\":\"2026-10-16T18:00:00Z\"}"),
                    @ExampleObject(name = "originUnavailable", value =
                            "{\"data\":{\"eligible\":false,\"reason\":\"origin_unavailable\","
                                    + STUDENT_EXAMPLE_TAIL
                                    + "\"timestamp\":\"2026-10-16T18:00:00Z\"}")
                })),
        @ApiResponse(responseCode = "401", description = "Falta identidad autenticada", content = @Content),
        @ApiResponse(responseCode = "403",
                description = "El usuario no es alumno, el nodo no está disponible o la unidad tiene una sección "
                        + "que Courses no encuentra",
                content = @Content),
        @ApiResponse(responseCode = "404",
                description = "Nodo inexistente en el curso, o Accounting no tiene la cuenta de vidas del "
                        + "alumno (código inventory.account-not-found)",
                content = @Content)
    })
    public GateEvaluation myEligibility(
            @Parameter(description = "Identificador del curso-cohorte", required = true)
            @PathVariable("courseId") UUID courseCohortId,
            @Parameter(description = "Identificador del nodo", required = true)
            @PathVariable UUID nodeId,
            @Parameter(hidden = true) @AuthenticationPrincipal UUID studentId) {
        return gateService.evaluateForStudent(courseCohortId, nodeId, studentId);
    }
}
