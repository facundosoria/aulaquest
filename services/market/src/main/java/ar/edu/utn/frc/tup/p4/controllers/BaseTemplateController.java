package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.configs.CallerOrganization;
import ar.edu.utn.frc.tup.p4.configs.MarketPermissions;
import ar.edu.utn.frc.tup.p4.configs.OpenApiExamples;
import ar.edu.utn.frc.tup.p4.configs.ServiceCallerGuard;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.templates.BaseTemplateDto;
import ar.edu.utn.frc.tup.p4.services.BaseTemplateService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Controller exposing the platform-wide base templates professors
 * curate course offers from (US-945).
 */
@RestController
@RequestMapping("${app.api.private-path:/api/market}/templates")
@RequiredArgsConstructor
@Tag(name = "Base Templates", description = "Platform-wide base templates professors curate course offers from")
public class BaseTemplateController {

    /**
     * RFC 9457 problem+json media type, reused across error response docs.
     */
    private static final String PROBLEM_JSON_MEDIA_TYPE = "application/problem+json";

    /**
     * Service handling base template queries.
     */
    private final BaseTemplateService baseTemplateService;

    /**
     * Lists the active base templates with their configurable parameters. The
     * templates are shared by every organization; the caller still needs one.
     *
     * @param organizationId organization of the caller, required
     * @return response entity with the active base templates
     */
    @Operation(
            summary = "Listar las plantillas base disponibles",
            description = "Devuelve las plantillas activas del Mercado con sus parámetros configurables, "
                    + "los valores permitidos y una configuración típica de ejemplo (US-945)."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Plantillas activas recuperadas con éxito",
                    content = @Content(
                            mediaType = "application/json",
                            array = @ArraySchema(schema = @Schema(implementation = BaseTemplateDto.class))
                    )
            ),
            @ApiResponse(
                    responseCode = "401",
                    description = "La petición no trae identidad validada por el Gateway",
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401, ref = OpenApiExamples.UNAUTHORIZED_401_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = "403",
                    description = "El usuario no es docente, administrador ni gestor",
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.FORBIDDEN_403, ref = OpenApiExamples.FORBIDDEN_403_REF)
                    )
            )
    })
    @RequirePermission(value = MarketPermissions.TEMPLATE_READ, legacyRoles = {"PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    @GetMapping
    public ResponseEntity<List<BaseTemplateDto>> getActiveTemplates(@CallerOrganization UUID organizationId) {
        return ResponseEntity.ok(baseTemplateService.getActiveTemplates());
    }
}
