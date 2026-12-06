package ar.edu.utn.frc.tup.p4.administration.controllers.llm.provider;

import ar.edu.utn.frc.tup.p4.administration.services.audit.ResolveAuditActor;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.CreateProviderCredentialRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.DiscoveredModelDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.ProviderCredentialSummaryDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.ProviderSummaryDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.TestModelRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.TestModelResponseDto;
import ar.edu.utn.frc.tup.p4.administration.services.llm.provider.LlmProviderService;
import ar.edu.utn.frc.tup.p4.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.common.dtos.PageDto;
import ar.edu.utn.frc.tup.p4.common.dtos.PageQueryDto;
import ar.edu.utn.frc.tup.p4.configs.OpenApiResponses;
import ar.edu.utn.frc.tup.p4.configs.security.BackofficePermissions;
import ar.edu.utn.frc.tup.p4.configs.security.LegacyRoles;
import ar.edu.utn.frc.tup.p4.configs.security.SecurityExpressions;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Controller exposing administrative management endpoints for LLM providers
 * and credentials by delegating to the upstream LLM service.
 */
@Tag(name = "LLM Providers", description = "Administrative management of LLM providers and credentials (HU04, ADMIN only)")
@RestController
@RequestMapping("${app.api.private-path:/api/backoffice}/llm")
@RequiredArgsConstructor
public class LlmProviderController {

    /** OpenAPI description for not found response. */
    private static final String NOT_FOUND_DESC = "Credential not found";

    /**
     * Application service for LLM providers.
     */
    private final LlmProviderService providerService;

    /**
     * Lists the supported LLM providers, one page at a time.
     *
     * @param query page and size, the default size is 10
     * @return page envelope of provider summaries, ordered by provider key
     */
    @Operation(summary = "List supported LLM providers",
            description = "Retrieves the catalog of supported LLM providers from the upstream service as a page "
                    + "(default size 10, ordered by provider key). Role: ADMIN only.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OpenApiResponses.HTTP_OK, description = "Page of supported providers"),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_BAD_REQUEST,
                    description = "Bad request: invalid page or size",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_UNAUTHORIZED,
                    description = OpenApiResponses.UNAUTHORIZED_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_FORBIDDEN,
                    description = OpenApiResponses.FORBIDDEN_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_SERVER_ERROR,
                    description = OpenApiResponses.SERVER_ERROR_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_BAD_GATEWAY,
                    description = OpenApiResponses.BAD_GATEWAY_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_SERVICE_UNAVAILABLE,
                    description = OpenApiResponses.UPSTREAM_UNAVAILABLE_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @GetMapping("/providers")
    @RequirePermission(value = BackofficePermissions.LLM_WRITE, legacyRoles = {LegacyRoles.ADMIN})
    public ResponseEntity<PageDto<ProviderSummaryDto>> listProviders(@Valid @ParameterObject PageQueryDto query) {
        PageDto<ProviderSummaryDto> providers = providerService.getProviders(query);
        return ResponseEntity.ok(providers);
    }

    /**
     * Lists the provider credentials without secrets, one page at a time.
     *
     * @param query page and size, the default size is 10
     * @return page envelope of credential summaries, ordered by credential id
     */
    @Operation(summary = "List provider credentials",
            description = "Lists registered provider credentials without exposing secrets, as a page "
                    + "(default size 10, ordered by credential id). Role: ADMIN only.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OpenApiResponses.HTTP_OK,
                    description = "Page of registered provider credentials"),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_BAD_REQUEST,
                    description = "Bad request: invalid page or size",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_UNAUTHORIZED,
                    description = OpenApiResponses.UNAUTHORIZED_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_FORBIDDEN,
                    description = OpenApiResponses.FORBIDDEN_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_SERVER_ERROR,
                    description = OpenApiResponses.SERVER_ERROR_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_BAD_GATEWAY,
                    description = OpenApiResponses.BAD_GATEWAY_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_SERVICE_UNAVAILABLE,
                    description = OpenApiResponses.UPSTREAM_UNAVAILABLE_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @GetMapping("/provider-credentials")
    @RequirePermission(value = BackofficePermissions.LLM_WRITE, legacyRoles = {LegacyRoles.ADMIN})
    public ResponseEntity<PageDto<ProviderCredentialSummaryDto>> listCredentials(
            @Valid @ParameterObject PageQueryDto query) {
        PageDto<ProviderCredentialSummaryDto> credentials = providerService.getCredentials(query);
        return ResponseEntity.ok(credentials);
    }

    /**
     * Registers a new provider credential on the upstream LLM service.
     *
     * @param request configuration and secrets
     * @return created credential summary
     */
    @Operation(summary = "Create provider credential",
            description = "Registers a new provider credential on the upstream LLM service. "
                    + "Secrets are write-only. Role: ADMIN only.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OpenApiResponses.HTTP_CREATED, description = "Credential registered successfully",
                    content = @Content(schema = @Schema(implementation = ProviderCredentialSummaryDto.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_BAD_REQUEST,
                    description = "Bad request: invalid payload or missing fields",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_UNAUTHORIZED,
                    description = OpenApiResponses.UNAUTHORIZED_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_FORBIDDEN,
                    description = OpenApiResponses.FORBIDDEN_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_CONFLICT,
                    description = "Conflict: credential already exists or conflicting provider state",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_SERVER_ERROR,
                    description = OpenApiResponses.SERVER_ERROR_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_BAD_GATEWAY,
                    description = OpenApiResponses.BAD_GATEWAY_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_SERVICE_UNAVAILABLE,
                    description = OpenApiResponses.UPSTREAM_UNAVAILABLE_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @PostMapping("/provider-credentials")
    @RequirePermission(value = BackofficePermissions.LLM_WRITE, legacyRoles = {LegacyRoles.ADMIN})
    @ResolveAuditActor
    public ResponseEntity<ProviderCredentialSummaryDto> createCredential(
            @Valid @RequestBody CreateProviderCredentialRequestDto request) {
        ProviderCredentialSummaryDto created = providerService.createCredential(request);
        URI location = URI.create("/api/backoffice/llm/provider-credentials/" + created.getCredentialId());
        return ResponseEntity.created(location).body(created);
    }

    /**
     * Disables a provider credential.
     *
     * @param credentialId identifier of the credential to disable
     * @return 204 No Content
     */
    @Operation(summary = "Disable provider credential",
            description = "Disables and revokes a registered provider credential. Role: ADMIN only.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OpenApiResponses.HTTP_NO_CONTENT, description = "Credential disabled successfully"),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_BAD_REQUEST,
                    description = OpenApiResponses.BAD_REQUEST_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_UNAUTHORIZED,
                    description = OpenApiResponses.UNAUTHORIZED_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_FORBIDDEN,
                    description = OpenApiResponses.FORBIDDEN_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_NOT_FOUND, description = NOT_FOUND_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_SERVER_ERROR,
                    description = OpenApiResponses.SERVER_ERROR_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_BAD_GATEWAY,
                    description = OpenApiResponses.BAD_GATEWAY_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_SERVICE_UNAVAILABLE,
                    description = OpenApiResponses.UPSTREAM_UNAVAILABLE_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @DeleteMapping("/provider-credentials/{credentialId}")
    @RequirePermission(value = BackofficePermissions.LLM_WRITE, legacyRoles = {LegacyRoles.ADMIN})
    @ResolveAuditActor
    public ResponseEntity<Void> disableCredential(
            @Parameter(description = "Credential identifier UUID") @PathVariable UUID credentialId) {
        providerService.disableCredential(credentialId);
        return ResponseEntity.noContent().build();
    }

    /**
     * Discovers models available for an active credential.
     *
     * @param credentialId identifier of the credential
     * @return list of discovered models
     */
    @Operation(summary = "Discover models for credential",
            description = "Discovers models available on the provider using the specified credential. Role: ADMIN only.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OpenApiResponses.HTTP_OK, description = "List of discovered models",
                    content = @Content(array = @ArraySchema(schema = @Schema(implementation = DiscoveredModelDto.class)))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_BAD_REQUEST,
                    description = OpenApiResponses.BAD_REQUEST_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_UNAUTHORIZED,
                    description = OpenApiResponses.UNAUTHORIZED_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_FORBIDDEN,
                    description = OpenApiResponses.FORBIDDEN_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_NOT_FOUND, description = NOT_FOUND_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_SERVER_ERROR,
                    description = OpenApiResponses.SERVER_ERROR_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_BAD_GATEWAY,
                    description = OpenApiResponses.BAD_GATEWAY_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_SERVICE_UNAVAILABLE,
                    description = OpenApiResponses.UPSTREAM_UNAVAILABLE_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @PostMapping("/provider-credentials/{credentialId}/discover-models")
    @RequirePermission(value = BackofficePermissions.LLM_WRITE, legacyRoles = {LegacyRoles.ADMIN})
    public ResponseEntity<List<DiscoveredModelDto>> discoverModels(
            @Parameter(description = "Credential identifier UUID") @PathVariable UUID credentialId) {
        List<DiscoveredModelDto> models = providerService.discoverModels(credentialId);
        return ResponseEntity.ok(models);
    }

    /**
     * Tests connectivity for a model using a credential.
     *
     * @param credentialId identifier of the credential
     * @param request      test parameters
     * @return connectivity test outcome
     */
    @Operation(summary = "Test model connectivity",
            description = "Tests connectivity and latency for a model through a credential. Role: ADMIN only.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OpenApiResponses.HTTP_OK, description = "Connectivity test result",
                    content = @Content(schema = @Schema(implementation = TestModelResponseDto.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_BAD_REQUEST,
                    description = "Bad request: invalid test parameters",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_UNAUTHORIZED,
                    description = OpenApiResponses.UNAUTHORIZED_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_FORBIDDEN,
                    description = OpenApiResponses.FORBIDDEN_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_NOT_FOUND, description = NOT_FOUND_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_SERVER_ERROR,
                    description = OpenApiResponses.SERVER_ERROR_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_BAD_GATEWAY,
                    description = OpenApiResponses.BAD_GATEWAY_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_SERVICE_UNAVAILABLE,
                    description = OpenApiResponses.UPSTREAM_UNAVAILABLE_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @PostMapping("/provider-credentials/{credentialId}/test-model")
    @RequirePermission(value = BackofficePermissions.LLM_WRITE, legacyRoles = {LegacyRoles.ADMIN})
    public ResponseEntity<TestModelResponseDto> testModel(
            @Parameter(description = "Credential identifier UUID") @PathVariable UUID credentialId,
            @Valid @RequestBody TestModelRequestDto request) {
        TestModelResponseDto response = providerService.testModel(credentialId, request);
        return ResponseEntity.ok(response);
    }
}
