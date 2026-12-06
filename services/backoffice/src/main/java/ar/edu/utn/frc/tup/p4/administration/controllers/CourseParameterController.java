package ar.edu.utn.frc.tup.p4.administration.controllers;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.CourseParameterDefaultDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ValidateParameterRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ValidationResult;
import ar.edu.utn.frc.tup.p4.administration.services.CourseParameterService;
import ar.edu.utn.frc.tup.p4.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.configs.OpenApiResponses;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Course parameter contract consumed by Courses (T02): defaults for its cache
 * and override validation (S3-05). Literal paths ({@code /course-defaults}) win
 * over {@code GET /parameters/{key}} in Spring mapping.
 */
@RestController
@RequestMapping({"${app.api.private-path:/api/backoffice}/parameters", "/api/administration/parameters"})
@RequiredArgsConstructor
@Tag(name = "Course Parameters", description = "Course parameter defaults and override validation for Courses (T02)")
public class CourseParameterController {

    /** Not found response description. */
    private static final String NOT_FOUND_DESCRIPTION = "Parameter does not exist or is a SYSTEM parameter";
    /** Not found response description of validate, which also needs an organization. */
    private static final String VALIDATE_NOT_FOUND_DESCRIPTION = NOT_FOUND_DESCRIPTION
            + "; organization context is required and query organization_id only asserts the header";
    /** Path key description. */
    private static final String KEY_DESCRIPTION = "Parameter identifier in registry (PAR-XX)";

    /** SpEL expression authorizing parameter reads for persons or services. */
    private static final String PARAMETER_READ_AUTH = "@parameterReadAuthorization.allowed()";

    /** Course parameter use cases. */
    private final CourseParameterService courseParameterService;

    /**
     * Lists course parameters filtered by lifecycle status.
     *
     * @param status lifecycle status filter (ACTIVE, DEPRECATED, or ALL)
     * @return COURSE parameters only
     */
    @Operation(summary = "Course parameter defaults",
            description = "Only COURSE parameters. "
                    + "Roles: ADMIN, PROFESSOR and services with backoffice.parameters.read.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OpenApiResponses.HTTP_OK, description = "Course parameter defaults"),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_FORBIDDEN, description = OpenApiResponses.FORBIDDEN_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_SERVER_ERROR, description = OpenApiResponses.SERVER_ERROR_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @GetMapping("/course-defaults")
    @PreAuthorize(PARAMETER_READ_AUTH)
    public List<CourseParameterDefaultDto> getCourseDefaults(
            @Parameter(description = "Filter by status: ACTIVE, DEPRECATED, or ALL", example = "ACTIVE")
            @RequestParam(name = "status", required = false) String status) {
        if (status == null || status.isBlank()) {
            return courseParameterService.getCourseDefaults();
        }
        return courseParameterService.getCourseDefaults(status);
    }

    /**
     * Lists effective course defaults after applying the required
     * organization's overrides.
     *
     * @return the effective COURSE values of the organization
     */
    @Operation(summary = "Effective course defaults for an organization",
            description = "Requires X-Organization-Id. Courses can use this route to load organization values.")
    @GetMapping("/course-defaults/effective")
    @PreAuthorize(PARAMETER_READ_AUTH)
    public List<CourseParameterDefaultDto> getEffectiveCourseDefaults() {
        return courseParameterService.getEffectiveCourseDefaults();
    }

    /**
     * Gets one course parameter with its current global value.
     *
     * @param key parameter identifier
     * @return the COURSE parameter
     */
    @Operation(summary = "Course parameter default by key",
            description = "Roles: ADMIN, PROFESSOR and services with backoffice.parameters.read.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OpenApiResponses.HTTP_OK, description = "Course parameter default"),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_FORBIDDEN, description = OpenApiResponses.FORBIDDEN_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_NOT_FOUND, description = NOT_FOUND_DESCRIPTION,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_SERVER_ERROR, description = OpenApiResponses.SERVER_ERROR_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @GetMapping("/course-defaults/{key}")
    @PreAuthorize(PARAMETER_READ_AUTH)
    public CourseParameterDefaultDto getCourseDefault(
            @Parameter(description = KEY_DESCRIPTION, example = "PAR-12")
            @PathVariable("key") String key) {
        return courseParameterService.getCourseDefault(key);
    }

    /**
     * Validates a candidate override value without persisting anything.
     *
     * @param key parameter identifier
     * @param request candidate value
     * @return validity, errors and the current global version
     */
    @Operation(summary = "Validate a course override value",
            description = "Does not persist nor emit events. Invalid values answer 200 with valid=false. "
                    + "Panel users (ADMIN, PROFESSOR) and services with backoffice.parameters.read. "
                    + "Requires X-Organization-Id; a service without it receives 403 organization-required. "
                    + "An optional organization_id query assertion must match the header.",
            parameters = @Parameter(in = ParameterIn.QUERY, name = "organization_id",
                    description = "Optional organization assertion; must match X-Organization-Id. "
                            + "The Gateway header supplies the organization for persons and services.",
                    schema = @Schema(type = "string", format = "uuid")))
    @ApiResponses(value = {
            @ApiResponse(responseCode = OpenApiResponses.HTTP_OK, description = "Validation outcome"),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_BAD_REQUEST, description = OpenApiResponses.BAD_REQUEST_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_FORBIDDEN, description = OpenApiResponses.FORBIDDEN_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_NOT_FOUND, description = VALIDATE_NOT_FOUND_DESCRIPTION,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OpenApiResponses.HTTP_SERVER_ERROR, description = OpenApiResponses.SERVER_ERROR_DESC,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PostMapping("/{key}/validate")
    @PreAuthorize(PARAMETER_READ_AUTH)
    public ValidationResult validate(
            @Parameter(description = KEY_DESCRIPTION, example = "PAR-12")
            @PathVariable("key") String key,
            @RequestBody(required = false) ValidateParameterRequestDto request) {
        Object candidateValue = request != null ? request.getValue() : null;
        return courseParameterService.validateCourseOverride(key, candidateValue);
    }
}
