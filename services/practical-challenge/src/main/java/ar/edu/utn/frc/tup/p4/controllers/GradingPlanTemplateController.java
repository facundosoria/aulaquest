package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanTemplateViews;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.services.GradingPlanTemplateService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Private library of reusable grading plan templates of the calling professor. */
@RestController
@RequestMapping("${app.api.private-path}/grading-plan-templates")
@RequirePerson
@RequirePermission(value = "practical-challenge.rubric.read", legacyRoles = {"PROFESSOR"})
@RequiredArgsConstructor
@ApiResponses({
        @ApiResponse(responseCode = "401", description = "Authentication required",
                content = @Content(schema = @Schema(implementation = ErrorApi.class))),
        @ApiResponse(responseCode = "403", description = "PROFESSOR role required",
                content = @Content(schema = @Schema(implementation = ErrorApi.class)))})
@SuppressWarnings("PMD.CommentSize")
public class GradingPlanTemplateController {
    /** Legacy professor role retained during authorization rollout. */
    private static final String PROFESSOR_ROLE = "PROFESSOR";

    /** Shared snake_case route parameter. */
    private static final String TEMPLATE_ID = "template_id";
    /** Template use cases, always scoped to the caller. */
    private final GradingPlanTemplateService service;

    /**
     * Lists the caller's templates.
     * @param language optional language filter, case-insensitive
     * @param authentication authenticated professor
     * @return a raw array, newest update first
     */
    @GetMapping
    @Operation(operationId = "listGradingPlanTemplates", summary = "List my grading plan templates",
            description = "Professor only. Returns a raw array of the caller's own templates, newest update first; "
            + "nobody else's template is ever returned. The optional language filter takes the enum name of the "
            + "document language (case-insensitive); an unknown value answers 400.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "The caller's templates"),
            @ApiResponse(responseCode = "400", description = "Unknown language",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))})
    public ResponseEntity<List<GradingPlanTemplateViews.Template>> list(
            @Parameter(description = "Language filter, e.g. JAVA") @RequestParam(name = "language", required = false)
            String language, @Parameter(hidden = true) Authentication authentication) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(service.list(authentication.getName(), language));
    }

    /**
     * Saves a new template.
     * @param request name and complete plan document
     * @param authentication authenticated professor
     * @return the saved template
     */
    @PostMapping
    @RequirePerson
    @RequirePermission(value = "practical-challenge.rubric.write", legacyRoles = {PROFESSOR_ROLE})
    @Operation(operationId = "createGradingPlanTemplate", summary = "Save a grading plan as a reusable template",
            description = "Professor only. The document is validated exactly like PUT /challenges/{challenge_id}/"
            + "grading-plan, minus anything challenge-specific, and stored normalized. The name is trimmed "
            + "(1 to 100 characters) and unique among the caller's templates ignoring case. At most 50 templates "
            + "per professor. The serialized document may have at most 100000 characters. "
            + "Applying a template needs no endpoint: load its document into the editor and save "
            + "it through PUT /challenges/{challenge_id}/grading-plan.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Template saved"),
            @ApiResponse(responseCode = "400", description = "Invalid document or name, duplicate name or limit reached",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))})
    public ResponseEntity<GradingPlanTemplateViews.Template> create(
            @Valid @RequestBody GradingPlanTemplateViews.WriteRequest request,
            @Parameter(hidden = true) Authentication authentication) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(service.create(authentication.getName(), request));
    }

    /**
     * Renames and rewrites a template.
     * @param templateId template identity
     * @param request name and complete plan document
     * @param authentication authenticated professor
     * @return the updated template
     */
    @PutMapping("/{template_id}")
    @RequirePerson
    @RequirePermission(value = "practical-challenge.rubric.write", legacyRoles = {PROFESSOR_ROLE})
    @Operation(operationId = "updateGradingPlanTemplate", summary = "Rename or rewrite one of my grading plan templates",
            description = "Professor only. Replaces name and document with the same rules as the creation. "
            + "Plans already saved on challenges are not affected.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Template updated"),
            @ApiResponse(responseCode = "400", description = "Invalid document or name, or the name belongs to another "
                    + "of the caller's templates", content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "404", description = "Unknown template or owned by another professor",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))})
    public ResponseEntity<GradingPlanTemplateViews.Template> update(@PathVariable(TEMPLATE_ID) UUID templateId,
            @Valid @RequestBody GradingPlanTemplateViews.WriteRequest request,
            @Parameter(hidden = true) Authentication authentication) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(service.update(authentication.getName(), templateId, request));
    }

    /**
     * Deletes a template.
     * @param templateId template identity
     * @param authentication authenticated professor
     * @return empty body
     */
    @DeleteMapping("/{template_id}")
    @RequirePerson
    @RequirePermission(value = "practical-challenge.rubric.write", legacyRoles = {PROFESSOR_ROLE})
    @Operation(operationId = "deleteGradingPlanTemplate", summary = "Delete one of my grading plan templates",
            description = "Professor only. Hard delete: nothing references a template, so plans already saved on "
            + "challenges are not affected.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Template deleted"),
            @ApiResponse(responseCode = "404", description = "Unknown template or owned by another professor",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))})
    public ResponseEntity<Void> delete(@PathVariable(TEMPLATE_ID) UUID templateId,
            @Parameter(hidden = true) Authentication authentication) {
        service.delete(authentication.getName(), templateId);
        return ResponseEntity.noContent().build();
    }
}
