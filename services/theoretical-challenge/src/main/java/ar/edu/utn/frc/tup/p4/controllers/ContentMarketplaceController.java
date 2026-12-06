package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.marketplace.ContentCopyRequest;
import ar.edu.utn.frc.tup.p4.dtos.marketplace.ContentCopyResponse;
import ar.edu.utn.frc.tup.p4.dtos.marketplace.ContentDescriptorResponse;
import ar.edu.utn.frc.tup.p4.security.EngineCallerGuard;
import ar.edu.utn.frc.tup.p4.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.security.OrganizationGuard;
import ar.edu.utn.frc.tup.p4.security.Permissions;
import ar.edu.utn.frc.tup.p4.security.ServiceScopes;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.services.ContentMarketplace;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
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
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

/**
 * HU89: las rutas que usa el marketplace del motor (G09-HU46) sobre el contenido de un desafio
 * publicado. Contrato acordado en la issue #82.
 *
 * <p>El motor nombra el origen con la referencia de material de su desafio, que para un desafio
 * teorico es el id del desafio ({@code sourceContentId} en la ruta): se resuelve al contenido
 * vigente, igual que al abrir un intento.</p>
 *
 * <p>CI-78: {@code hasRole('MS')} no alcanza. La copia exige ademas el scope que ofrecemos en
 * {@code tpi-integration.yml} y que quien llama sea el motor. La audiencia del token la valida el
 * gateway antes de que la request llegue aca.</p>
 */
@RestController
@RequiredArgsConstructor
@RequestMapping(value = "${app.paths.contents}", produces = "application/json")
public class ContentMarketplaceController {

    /** El scope de la copia, el que ofrecemos en tpi-integration.yml y pide el cliente del motor. */
    public static final String COPY_SCOPE = "theoretical-challenge.content.copy";

    /** CI-78: un servicio con el scope de copia; cual servicio, lo decide {@link EngineCallerGuard}. */
    private static final String ENGINE_COPY = "hasRole('MS') and hasAuthority('" + COPY_SCOPE + "')";

    /**
     * El descriptor es una lectura: el contrato del motor ({@code tpi-engine-challenge},
     * {@code docs/integration/microservice-contracts.md}) usa {@code correction.request} para las lecturas de Tema 04 y
     * {@code content.copy} para duplicar, y el motor lo pide con {@code correction.request} para la vista previa y la
     * publicacion. Se aceptan los dos: ambos los tiene solo el motor y el descriptor nunca trae claves.
     */
    private static final String ENGINE_DESCRIPTOR = "hasRole('MS') and (hasAuthority('"
            + ServiceScopes.CORRECTION_REQUEST + "') or hasAuthority('" + COPY_SCOPE + "'))";

    /** Codigos y textos que repiten las anotaciones de la documentacion. */
    private static final String OK = "200";
    /** Otro servicio, sin el scope, o un usuario. */
    private static final String FORBIDDEN = "403";
    /** Sin contenido o sin copia. */
    private static final String NOT_FOUND = "404";
    /** Not-found message used for a missing copy and for an unscoped or foreign organization request. */
    private static final String NO_COPY = "todavia no hay una copia confirmada para ese destino";
    /** Otro servicio, o un usuario. */
    private static final String FORBIDDEN_ENGINE = "Quien llama no es el motor, o no tiene el scope";

    /** Copia y vista previa. */
    private final ContentMarketplace marketplace;

    /** CI-78: solo el motor. */
    private final EngineCallerGuard engine;

    /** HU112: the organization of every resource named by id. */
    private final OrganizationGuard organizations;

    /**
     * HU89 CA1-CA3: copia el contenido vigente de un desafio publicado al desafio nuevo.
     *
     * @param organizationId HU112: optional query assertion against the gateway organization context
     * @param caller          el servicio que llama
     * @param sourceContentId la referencia de material del motor: el id del desafio publicado
     * @param request         revision esperada, destino y profesor
     * @return 201 con la copia nueva, o 200 con la que ya se habia hecho para ese destino
     */
    @PostMapping("/{sourceContentId}/copy")
    @PreAuthorize(ENGINE_COPY)
    @RequirePermission(value = Permissions.MARKETPLACE_WRITE, serviceScopes = COPY_SCOPE)
    @Operation(summary = "Copiar el contenido de un desafio publicado (lo llama el motor)",
            description = "HU89: idempotente por new_challenge_id. Un reintento con los mismos datos devuelve la "
                    + "misma copia aunque el origen se haya editado o retirado despues")
    @ApiResponse(responseCode = "201", description = "Copia nueva")
    @ApiResponse(responseCode = OK, description = "Reintento con los mismos datos: la copia ya estaba hecha")
    @ApiResponse(responseCode = "400", description = "Falta un dato o tiene un formato invalido",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = FORBIDDEN, description = FORBIDDEN_ENGINE,
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = NOT_FOUND, description = "El desafio publicado no tiene contenido",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = "409", description = "La revision ya no es la vigente, o el destino ya tiene una copia "
            + "con otros datos o contenido propio",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    public ResponseEntity<ContentCopyResponse> copy(@AuthenticationPrincipal final GatewayPrincipal caller,
                                                    @PathVariable final UUID sourceContentId,
                                                    @Valid @RequestBody final ContentCopyRequest request,
            @Parameter(name = OrganizationGuard.ORGANIZATION_PARAM, required = false,
                    description = "Organización del desafío de origen",
                    schema = @Schema(type = "string", format = "uuid"))
            @RequestParam(name = OrganizationGuard.ORGANIZATION_PARAM, required = false)
            final String organizationId) {
        engine.requireEngine(caller);
        organizations.requireAssertedChallenge(organizations.requireOrganization(caller, organizationId,
                OrganizationGuard.NO_CHALLENGE_CONTENT), sourceContentId);
        final ContentMarketplace.Copy copy = marketplace.copy(sourceContentId, request);
        return ResponseEntity.status(copy.created() ? HttpStatus.CREATED : HttpStatus.OK).body(copy.copy());
    }

    /**
     * HU89 CA4: la copia confirmada para un destino, para reconciliar una respuesta perdida.
     *
     * @param organizationId HU112: optional query assertion against the gateway organization context
     * @param caller         el servicio que llama
     * @param newChallengeId el desafio destino
     * @return la copia confirmada
     */
    @GetMapping("/copies/{newChallengeId}")
    @PreAuthorize(ENGINE_COPY)
    @RequirePermission(value = Permissions.MARKETPLACE_READ, serviceScopes = COPY_SCOPE)
    @Operation(summary = "Consultar la copia de un destino (lo llama el motor)")
    @ApiResponse(responseCode = OK, description = "La copia confirmada")
    @ApiResponse(responseCode = FORBIDDEN, description = FORBIDDEN_ENGINE,
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = NOT_FOUND, description = "Todavia no hay una copia confirmada para ese destino",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    public ResponseEntity<ContentCopyResponse> findCopy(@AuthenticationPrincipal final GatewayPrincipal caller,
                                                        @PathVariable final UUID newChallengeId,
            @Parameter(name = OrganizationGuard.ORGANIZATION_PARAM, required = false,
                    description = "Organización del desafío de destino",
                    schema = @Schema(type = "string", format = "uuid"))
            @RequestParam(name = OrganizationGuard.ORGANIZATION_PARAM, required = false)
            final String organizationId) {
        engine.requireEngine(caller);
        organizations.requireAssertedChallenge(organizations.requireOrganization(caller, organizationId, NO_COPY),
                newChallengeId, NO_COPY);
        // HU112: the same ErrorApi 404 as any missing row, not an empty body (the starter guard's contract).
        return marketplace.findCopy(newChallengeId)
                .map(ResponseEntity::ok)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        NO_COPY));
    }

    /**
     * HU89 CA5: el contenido vigente con su revision y sin claves, para publicar y previsualizar.
     *
     * @param organizationId HU112: optional query assertion against the gateway organization context
     * @param caller          el servicio que llama
     * @param sourceContentId la referencia de material del motor: el id del desafio
     * @return la vista previa con la revision
     */
    @GetMapping("/{sourceContentId}/descriptor")
    @PreAuthorize(ENGINE_DESCRIPTOR)
    @RequirePermission(value = Permissions.MARKETPLACE_READ,
            serviceScopes = {ServiceScopes.CORRECTION_REQUEST, COPY_SCOPE})
    @Operation(summary = "Leer la revision y la vista previa de un contenido (lo llama el motor)",
            description = "HU89: la revision es la que el motor congela al publicar y exige al copiar. "
                    + "Nunca trae la clave de correccion")
    @ApiResponse(responseCode = OK, description = "El contenido vigente, sin claves")
    @ApiResponse(responseCode = FORBIDDEN, description = FORBIDDEN_ENGINE,
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = NOT_FOUND, description = "El desafio no tiene contenido",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    public ResponseEntity<ContentDescriptorResponse> describe(@AuthenticationPrincipal final GatewayPrincipal caller,
                                                              @PathVariable final UUID sourceContentId,
            @Parameter(name = OrganizationGuard.ORGANIZATION_PARAM, required = false,
                    description = "Organización del desafío",
                    schema = @Schema(type = "string", format = "uuid"))
            @RequestParam(name = OrganizationGuard.ORGANIZATION_PARAM, required = false)
            final String organizationId) {
        engine.requireEngine(caller);
        organizations.requireAssertedChallenge(organizations.requireOrganization(caller, organizationId,
                OrganizationGuard.NO_CHALLENGE_CONTENT), sourceContentId);
        return ResponseEntity.ok(marketplace.describe(sourceContentId));
    }
}
