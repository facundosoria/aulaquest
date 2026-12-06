package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.security.Permissions;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.attempts.WizardAnswerRequest;
import ar.edu.utn.frc.tup.p4.dtos.attempts.WizardAnswerResponse;
import ar.edu.utn.frc.tup.p4.dtos.attempts.WizardCurrentQuestionResponse;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.security.OrganizationGuard;
import ar.edu.utn.frc.tup.p4.services.WizardAttemptService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * HU79 - El intento del cuestionario del mago: el alumno lo resuelve de a una pregunta.
 *
 * <p>Lo usa el front del alumno por el gateway, como la vista comun del intento. Solo una persona
 * con rol de alumno: sin la restriccion, cualquier autenticado (tambien otro microservicio con
 * token de servicio) podria llamarlo. Que el intento sea suyo lo comprueba el servicio.</p>
 */
@RestController
@RequiredArgsConstructor
@RequestMapping(value = "${app.paths.attempts}", produces = "application/json")
public class WizardAttemptController {

    /** Respuesta correcta. */
    private static final String OK = "200";

    /** Pedido mal formado. */
    private static final String BAD_REQUEST = "400";

    /** Intento ajeno, o quien llama no es un alumno. */
    private static final String FORBIDDEN = "403";

    /** La descripcion del 403, igual en las dos rutas. */
    private static final String FOREIGN_ATTEMPT = "El intento es de otro alumno, o quien llama no es un alumno";

    /** La descripcion del 404, igual en las dos rutas. */
    private static final String NO_ATTEMPT = "No existe el intento (code THEORY_ATTEMPT_NOT_FOUND)";

    /** Intento inexistente. */
    private static final String NOT_FOUND = "404";

    /** Cuestionario que no es del mago, pregunta que no es la actual o respuesta bloqueada. */
    private static final String CONFLICT = "409";

    /** El intento del mago: la pregunta actual y, desde la confirmacion, las respuestas. */
    private final WizardAttemptService wizard;

    /** HU112: the organization of every resource named by id. */
    private final OrganizationGuard organizations;

    /**
     * HU79 CA1: la pregunta en la que esta el alumno, con su posicion y el total, sin las siguientes.
     *
     * @param student   el alumno del gateway
     * @param attemptId el intento
     * @return la pregunta actual, o el cuestionario terminado; sin cache
     */
    @GetMapping("/{attemptId}/wizard/current")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ATTEMPT_READ, legacyRoles = Permissions.STUDENT)
    @Operation(summary = "Leer la pregunta actual del cuestionario del mago",
            description = "Devuelve solo la pregunta en la que esta el alumno, sin la clave de correccion, con su "
                    + "posicion y el total. Con finished en true ya confirmo todas y no hay pregunta: el front pasa "
                    + "al resultado del intento.")
    @ApiResponse(responseCode = OK, description = "La pregunta actual, o el cuestionario terminado")
    @ApiResponse(responseCode = FORBIDDEN, description = FOREIGN_ATTEMPT,
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = NOT_FOUND, description = NO_ATTEMPT,
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = CONFLICT,
            description = "El intento es de un cuestionario comun ('quiz_mode: attempt.wizard.not_wizard')",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    public ResponseEntity<WizardCurrentQuestionResponse> current(
            @AuthenticationPrincipal final GatewayPrincipal student, @PathVariable final UUID attemptId) {
        organizations.requireAttempt(student, attemptId);
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(wizard.current(student.id(), attemptId));
    }

    /**
     * HU79 CA2 y CA3: el alumno confirma la respuesta de la pregunta actual. Se corrige en ese
     * momento, queda bloqueada y se informa si es correcta, nunca cual era la correcta.
     *
     * @param student   el alumno del gateway
     * @param attemptId el intento
     * @param request   la pregunta y la respuesta
     * @return si acerto, la posicion de la pregunta y si quedan preguntas
     */
    @PostMapping(value = "/{attemptId}/wizard/answers", consumes = "application/json")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ATTEMPT_WRITE, legacyRoles = Permissions.STUDENT)
    @Operation(summary = "Confirmar la respuesta de la pregunta actual del cuestionario del mago",
            description = "Corrige la pregunta en ese momento y la bloquea. Informa si es correcta, nunca cual era la "
                    + "correcta, y si quedan preguntas. Confirmar otra vez la misma respuesta devuelve el mismo "
                    + "resultado; con otra respuesta, 409. La opcion se indica por su posicion original "
                    + "(selected_index), no por el lugar en que se mostro.")
    @ApiResponse(responseCode = OK, description = "La pregunta quedo confirmada")
    @ApiResponse(responseCode = BAD_REQUEST,
            description = "Falta la pregunta o la respuesta, la respuesta no es un objeto JSON, o la respuesta tiene "
                    + "claves que colisionan o supera el tamano maximo",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = FORBIDDEN, description = FOREIGN_ATTEMPT,
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = NOT_FOUND, description = NO_ATTEMPT,
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = CONFLICT,
            description = "El intento es de un cuestionario comun ('quiz_mode: attempt.wizard.not_wizard'), la "
                    + "pregunta no es la actual, incluida una que no es del intento "
                    + "('item_version_id: attempt.wizard.not_current_question'), ya tenia otra respuesta "
                    + "('item_version_id: attempt.wizard.answer_locked'), o el intento esta cerrado o vencio su plazo",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    public ResponseEntity<WizardAnswerResponse> confirm(@AuthenticationPrincipal final GatewayPrincipal student,
                                                        @PathVariable final UUID attemptId,
                                                        @Valid @RequestBody final WizardAnswerRequest request) {
        organizations.requireAttempt(student, attemptId);
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(wizard.confirm(student.id(), attemptId, request));
    }
}
