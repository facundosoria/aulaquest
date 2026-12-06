package ar.edu.utn.frc.tup.p4.administration.controllers.llm.model;

import ar.edu.utn.frc.tup.p4.administration.services.audit.ResolveAuditActor;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import org.springframework.security.access.prepost.PreAuthorize;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.model.DeployModelRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.model.LlmModelDto;
import ar.edu.utn.frc.tup.p4.administration.services.llm.model.LlmModelService;
import ar.edu.utn.frc.tup.p4.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.common.dtos.PageDto;
import ar.edu.utn.frc.tup.p4.common.dtos.PageQueryDto;
import ar.edu.utn.frc.tup.p4.configs.OpenApiResponses;
import ar.edu.utn.frc.tup.p4.configs.security.BackofficePermissions;
import ar.edu.utn.frc.tup.p4.configs.security.LegacyRoles;
import ar.edu.utn.frc.tup.p4.configs.security.SecurityExpressions;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Controller exposing the ADMIN model and activation screen by delegating to the
 * LLM service (T07) through the outbound client. No local tables or domain logic.
 */
@Tag(name = "LLM Models", description = "Administrative management of deployed and active evaluator LLM models (HU05, ADMIN only)")
@RestController
@RequestMapping("${app.api.private-path:/api/backoffice}/llm")
@RequiredArgsConstructor
public class LlmModelController {

    /** Shared method-security rule that excludes service principals. */
    private static final String HUMAN_PRINCIPAL_ONLY = SecurityExpressions.PERSONS_ONLY;

    /** OpenAPI description for model not found response. */
    private static final String NOT_FOUND_DESC = "Model not found";

    /** Application service of the model facade. */
    private final LlmModelService modelService;

    /**
     * Lists the deployed evaluator models, one page at a time.
     *
     * @param query page and size, the default size is 10.
     * @return the page envelope of models, in the order T07 returns them.
     */
    @Operation(summary = "List evaluator models",
            description = "Lists the deployed evaluator models on the upstream LLM service as a page "
                    + "(default size 10, in the order T07 returns them). Role: ADMIN only.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OpenApiResponses.HTTP_OK,
                    description = "Page of deployed evaluator models"),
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
    @GetMapping("/models")
    @PreAuthorize(HUMAN_PRINCIPAL_ONLY)
    @RequirePermission(value = BackofficePermissions.LLM_WRITE, legacyRoles = {LegacyRoles.ADMIN})
    public ResponseEntity<PageDto<LlmModelDto>> listModels(@Valid @ParameterObject PageQueryDto query) {
        return ResponseEntity.ok(modelService.getModels(query));
    }

    /**
     * Returns the evaluator model currently active, if any.
     *
     * @return the active model, or 204 No Content when none is active: having no
     *         active model is a valid state, not an error.
     */
    @Operation(summary = "Get active evaluator model",
            description = "Retrieves the currently active evaluator model, or 204 No Content if none is active. "
                    + "Role: ADMIN only.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OpenApiResponses.HTTP_OK, description = "Active evaluator model",
                    content = @Content(schema = @Schema(implementation = LlmModelDto.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_NO_CONTENT, description = "No model is currently active"),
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
    @GetMapping("/models/active")
    @PreAuthorize(HUMAN_PRINCIPAL_ONLY)
    @RequirePermission(value = BackofficePermissions.LLM_WRITE, legacyRoles = {LegacyRoles.ADMIN})
    public ResponseEntity<LlmModelDto> getActiveModel() {
        return modelService.getActiveModel()
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    /**
     * Deploys a new evaluator model using a provider credential.
     *
     * @param request the deployment request.
     * @return 201 with the deployed model; no Location header because this facade
     *         exposes no GET by id.
     */
    @Operation(summary = "Deploy evaluator model",
            description = "Deploys a new evaluator model using a credential. Starts in PENDING_REVIEW. Role: ADMIN only.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OpenApiResponses.HTTP_CREATED, description = "Model deployed successfully",
                    content = @Content(schema = @Schema(implementation = LlmModelDto.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_BAD_REQUEST,
                    description = "Bad request: validation error or invalid parameter range",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_UNAUTHORIZED,
                    description = OpenApiResponses.UNAUTHORIZED_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_FORBIDDEN,
                    description = OpenApiResponses.FORBIDDEN_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_NOT_FOUND, description = "Credential not found",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_CONFLICT,
                    description = "Conflict: model deployment conflict",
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
    @PostMapping("/models")
    @PreAuthorize(HUMAN_PRINCIPAL_ONLY)
    @RequirePermission(value = BackofficePermissions.LLM_WRITE, legacyRoles = {LegacyRoles.ADMIN})
    @ResolveAuditActor
    public ResponseEntity<LlmModelDto> deployModel(@Valid @RequestBody DeployModelRequestDto request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(modelService.deployModel(request));
    }

    /**
     * Activates an evaluator model.
     *
     * @param id the model id.
     * @return the activated model.
     */
    @Operation(summary = "Activate evaluator model",
            description = "Activates a deployed evaluator model by delegating to T07. T07 rejects activation "
                    + "if the model is not approved and the Backoffice translates its 409. Role: ADMIN only.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OpenApiResponses.HTTP_OK, description = "Model activated successfully",
                    content = @Content(schema = @Schema(implementation = LlmModelDto.class))),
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
            @ApiResponse(responseCode = OpenApiResponses.HTTP_CONFLICT,
                    description = "Conflict: model cannot be activated (not approved)",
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
    @PostMapping("/models/{id}/activate")
    @PreAuthorize(HUMAN_PRINCIPAL_ONLY)
    @RequirePermission(value = BackofficePermissions.LLM_WRITE, legacyRoles = {LegacyRoles.ADMIN})
    @ResolveAuditActor
    public ResponseEntity<LlmModelDto> activateModel(
            @Parameter(description = "Model identifier UUID") @PathVariable("id") UUID id) {
        return ResponseEntity.ok(modelService.activateModel(id));
    }

    /**
     * Deletes an evaluator model.
     *
     * @param id the model id.
     * @return 204 No Content.
     */
    @Operation(summary = "Delete evaluator model",
            description = "Deletes a deployed evaluator model. Role: ADMIN only.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OpenApiResponses.HTTP_NO_CONTENT, description = "Model deleted successfully"),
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
    @DeleteMapping("/models/{id}")
    @PreAuthorize(HUMAN_PRINCIPAL_ONLY)
    @RequirePermission(value = BackofficePermissions.LLM_WRITE, legacyRoles = {LegacyRoles.ADMIN})
    @ResolveAuditActor
    public ResponseEntity<Void> deleteModel(
            @Parameter(description = "Model identifier UUID") @PathVariable("id") UUID id) {
        modelService.deleteModel(id);
        return ResponseEntity.noContent().build();
    }
}
