package ar.edu.utn.frc.tup.p4.progress.controller;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.platform.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.progress.service.NodeCountedAttemptQuery;
import ar.edu.utn.frc.tup.p4.shared.api.progress.NodeCountedAttemptResponse;
import ar.edu.utn.frc.tup.p4.shared.error.InvalidIdentityException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * Reads the attempt that represents a roadmap node (#316).
 *
 * <p>Roadmap uses it to offer "Ver feedback" on the counted attempt and "Repetir" only while
 * attempts are left. Both routes are reads: they never open an attempt nor create a workspace.
 */
@RestController
@RequiredArgsConstructor
@Tag(name = "Calificaciones",
        description = "Consulta de notas totales de una comision y de su desglose por desafio")
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public class NodeAttemptController {
    /** Node attempt use case. */
    private final NodeCountedAttemptQuery nodeCountedAttemptQuery;

    /**
     * Reads the node attempt of the authenticated student.
     *
     * @param courseId course cohort of the node
     * @param nodeId roadmap node
     * @param challengeId challenge the node shows
     * @param authentication identity propagated by the Gateway
     * @return the node attempt
     */
    @GetMapping("${app.api.private-path}/courses/{courseId}/students/me/nodes/{nodeId}/challenges/{challengeId}"
            + "/counted-attempt")
    @RequirePermission(value = "engine-challenge.node-attempt.read", legacyRoles = {"STUDENT", "PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(
            operationId = "getOwnNodeCountedAttempt",
            summary = "Consultar mi intento que cuenta en un nodo",
            description = "Devuelve el intento del alumno autenticado que representa el nodo segun la regla del "
                    + "desafio (BEST, LAST o FIRST_PASSED), su nota, el veredicto y los intentos que le quedan. "
                    + "Si no hay intento que cuente, state explica por que. Nunca abre un intento.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Intento del nodo obtenido",
                    content = @Content(schema = @Schema(implementation = NodeCountedAttemptResponse.class))),
            @ApiResponse(responseCode = "401", description = "Identidad ausente o invalida", content = @Content),
            @ApiResponse(responseCode = "403", description = "Acceso denegado o curso no asignado", content = @Content)
    })
    public ResponseEntity<NodeCountedAttemptResponse> getOwnNodeCountedAttempt(
            @Parameter(description = "Identificador unico del curso o cohorte")
            @PathVariable("courseId") UUID courseId,
            @Parameter(description = "Nodo del roadmap")
            @PathVariable("nodeId") UUID nodeId,
            @Parameter(description = "Desafio que muestra el nodo")
            @PathVariable("challengeId") UUID challengeId,
            Authentication authentication) {
        return ResponseEntity.ok(nodeCountedAttemptQuery.read(
                extractUserId(authentication), extractRoles(authentication), organizationOf(authentication),
                courseId, nodeId, challengeId, null));
    }

    /**
     * Reads the node attempt of one student of the commission.
     *
     * @param courseId course cohort of the node
     * @param studentId student the professor reviews
     * @param nodeId roadmap node
     * @param challengeId challenge the node shows
     * @param authentication identity propagated by the Gateway
     * @return the node attempt
     */
    @GetMapping("${app.api.private-path}/courses/{courseId}/students/{studentId}/nodes/{nodeId}"
            + "/challenges/{challengeId}/counted-attempt")
    @RequirePermission(value = "engine-challenge.node-attempt.read", legacyRoles = {"STUDENT", "PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(
            operationId = "getStudentNodeCountedAttempt",
            summary = "Consultar el intento que cuenta de un alumno en un nodo",
            description = "Igual que la consulta propia, para el alumno pedido. Un alumno solo puede consultarse "
                    + "a si mismo; el profesor o gestor debe estar asignado al curso.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Intento del nodo obtenido",
                    content = @Content(schema = @Schema(implementation = NodeCountedAttemptResponse.class))),
            @ApiResponse(responseCode = "401", description = "Identidad ausente o invalida", content = @Content),
            @ApiResponse(responseCode = "403", description = "Acceso denegado o curso no asignado", content = @Content)
    })
    public ResponseEntity<NodeCountedAttemptResponse> getStudentNodeCountedAttempt(
            @Parameter(description = "Identificador unico del curso o cohorte")
            @PathVariable("courseId") UUID courseId,
            @Parameter(description = "Alumno consultado")
            @PathVariable("studentId") UUID studentId,
            @Parameter(description = "Nodo del roadmap")
            @PathVariable("nodeId") UUID nodeId,
            @Parameter(description = "Desafio que muestra el nodo")
            @PathVariable("challengeId") UUID challengeId,
            Authentication authentication) {
        return ResponseEntity.ok(nodeCountedAttemptQuery.read(
                extractUserId(authentication), extractRoles(authentication), organizationOf(authentication),
                courseId, nodeId, challengeId, studentId));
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
