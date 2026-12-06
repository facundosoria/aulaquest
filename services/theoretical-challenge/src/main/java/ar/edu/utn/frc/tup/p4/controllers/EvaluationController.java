package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.hu16.ClosureAcknowledgementResponse;
import ar.edu.utn.frc.tup.p4.dtos.hu16.ClosureDispatchRequest;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidDispatchSignatureException;
import ar.edu.utn.frc.tup.p4.security.CallerDeniedException;
import ar.edu.utn.frc.tup.p4.security.DispatchSignatureValidator;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.security.OrganizationGuard;
import ar.edu.utn.frc.tup.p4.security.Permissions;
import ar.edu.utn.frc.tup.p4.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.security.ServiceScopes;
import ar.edu.utn.frc.tup.p4.services.EvaluationService;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;

/**
 * Handles the theoretical attempt closure dispatch sent by G09 (HU16).
 *
 * <p>G09 calls with its own {@code client_credentials} token, issued for our
 * audience and carrying the scope we offer for this operation. The gateway
 * validates the token and injects the identity headers; this endpoint checks,
 * independently:</p>
 * <ol>
 *   <li>the {@code theoretical-challenge.correction.request} scope authority;</li>
 *   <li>{@code X-Service-Id} equal to {@code app.correction.dispatcher-service-id}
 *       ({@code engine-challenge-service}): the scope says what, the id says who;</li>
 *   <li>whatever extra proof {@link DispatchSignatureValidator} demands for the
 *       active profile (a non-blank {@code X-Firma-Despacho} in dev/test, none in
 *       prod, where the origin is proven by the token).</li>
 * </ol>
 *
 * <p>CI-78 - {@code hasRole('MS')} alone is insufficient: every service principal
 * receives {@code ROLE_MS} regardless of which service it actually is.</p>
 *
 * <p>The path comes from configuration, never hard-coded, so the gateway prefix
 * ({@code /api} or none) can be changed with a single property.</p>
 */
@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping("${app.api.private-path}/evaluations")
public class EvaluationController {

    /** Header name for the dispatch signature (CI-77). */
    private static final String DISPATCH_SIGNATURE_HEADER = "X-Firma-Despacho";

    /** Evaluation service. */
    private final EvaluationService evaluationService;

    /** HU112: requires the engine to assert the organization of the attempt. */
    private final OrganizationGuard organizations;

    /** Dispatch signature validator (stub in dev/test, real impl in prod). */
    private final DispatchSignatureValidator signatureValidator;

    /** Object mapper used to compute the request body hash. */
    private final JsonMapper objectMapper;

    /** Service id G09 registers with, expected in X-Service-Id (CI-78). */
    @Value("${app.correction.dispatcher-service-id}")
    private String dispatcherServiceId;

    /**
     * Receives and acknowledges a closure dispatch from G09.
     *
     * <p>Always responds with HTTP 202. The grade is never included in the response.</p>
     *
     * <p>Deprecada (documento de integracion del Motor, punto 11): el motor no la llama desde que el
     * alumno entrega en este servicio (S05a, HU65). Se conserva por la HU16 hasta que se retire en
     * un PR aparte.</p>
     *
     * @param serviceId   value of the {@code X-Service-Id} gateway header
     * @param signature   value of the {@code X-Firma-Despacho} header
     * @param request     the closure dispatch payload
     * @param caller      the principal built by {@code GatewayIdentityFilter}
     * @param organizationId HU112: optional query assertion against the gateway organization context
     * @return 202 with the evaluation ID, status and correction indicator
     */
    @Operation(
            summary = "Close a theoretical attempt (G09 dispatch)",
            deprecated = true,
            description = "DEPRECATED: the engine does not call this route. The student submits in this service "
                    + "(POST /attempts/{id}/submit) and the engine learns of it through ATTEMPT_FINALIZED and "
                    + "GET /attempts/{id}/finalized. Receives the closure dispatch from the "
                    + "engine-challenge-service (G09). "
                    + "Idempotent by deliveryId. Always responds 202 — the grade is never returned. "
                    + "El contrato de este endpoint no cambia con los tipos de pregunta nuevos (HU37: respuesta corta, "
                    + "numerica, palabra perdida, emparejamiento aleatorio; HU39: arrastrar y soltar; HU40: Cloze): el "
                    + "pedido no trae preguntas ni respuestas por tipo, y la correccion de cada tipo ocurre despues "
                    + "dentro del servicio, sin tocar la respuesta 202.")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "202",
                    description = "Dispatch accepted",
                    content = @Content(
                            schema = @Schema(implementation = ClosureAcknowledgementResponse.class))),
            @ApiResponse(
                    responseCode = "403",
                    description = "Missing scope, wrong service ID or invalid dispatch signature",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "404",
                    description = "El intento no existe o pertenece a otra organización",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "500",
                    description = "Internal server error",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PostMapping
    @PreAuthorize("hasRole('MS')")
    @RequirePermission(value = Permissions.CORRECTION_WRITE, serviceScopes = ServiceScopes.CORRECTION_REQUEST)
    public ResponseEntity<ClosureAcknowledgementResponse> dispatch(
            @RequestHeader(value = IdentityHeaders.SERVICE_ID, required = false) final String serviceId,
            @RequestHeader(value = DISPATCH_SIGNATURE_HEADER, required = false) final String signature,
            @Valid @RequestBody final ClosureDispatchRequest request,
            @AuthenticationPrincipal final GatewayPrincipal caller,
            @Parameter(name = OrganizationGuard.ORGANIZATION_PARAM, required = false,
                    description = "Organización del intento",
                    schema = @Schema(type = "string", format = "uuid"))
            @RequestParam(name = OrganizationGuard.ORGANIZATION_PARAM, required = false)
            final String organizationId) {

        // CI-78: hasRole('MS') is not enough — every service principal gets that role.
        // We must verify the specific service ID that G09 registers with (CA4).
        if (serviceId == null || !dispatcherServiceId.equals(serviceId)) {
            throw new CallerDeniedException(
                    "el servicio no esta autorizado a despachar cierres");
        }

        organizations.requireAssertedAttempt(organizations.requireOrganization(caller, organizationId,
                OrganizationGuard.NO_ATTEMPT), request.getDeliveryId());

        // CA3: whatever extra proof the active profile demands (see the validator).
        try {
            final String bodyHash = sha256Base64(request);
            signatureValidator.validate(signature, request.getDeliveryId().toString(), bodyHash);
        } catch (InvalidDispatchSignatureException ex) {
            throw new CallerDeniedException(ex.getMessage(), ex);
        }

        final ClosureAcknowledgementResponse response = evaluationService.dispatch(request);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(response);
    }

    /**
     * Computes the SHA-256 hash of the serialized request body, base64-encoded.
     *
     * @param request the closure dispatch request
     * @return base64-encoded SHA-256 digest
     */
    private String sha256Base64(final ClosureDispatchRequest request) {
        final byte[] json = objectMapper.writeValueAsBytes(request);
        try {
            final MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return Base64.getEncoder().encodeToString(digest.digest(json));
        } catch (NoSuchAlgorithmException ex) {
            // La especificacion de la JVM garantiza SHA-256: esta rama no deberia ejecutarse nunca.
            throw new IllegalStateException("la JVM no ofrece SHA-256", ex);
        }
    }

}
