package ar.edu.utn.frc.tup.p4.criteria.web;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.dtos.CriteriaCatalogResponse;
import ar.edu.utn.frc.tup.p4.dtos.CriteriaPresetsResponse;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.services.CriteriaRubricService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import lombok.RequiredArgsConstructor;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only catalog of the configurable criteria and the level presets. The set of criteria is
 * closed: a rubric can only choose among them and configure their validated parameters.
 */
@RestController
@RequestMapping("${app.api.private-path}")
@RequirePerson
@RequirePermission(value = "practical-challenge.rubric.read", legacyRoles = {"PROFESSOR"})
@RequiredArgsConstructor
@ApiResponses({@ApiResponse(responseCode = "200", description = "Catalog or presets"),
        @ApiResponse(responseCode = "400", description = "Unknown language"),
        @ApiResponse(responseCode = "401", description = "Authentication required"),
        @ApiResponse(responseCode = "403", description = "PROFESSOR role required")})
@SuppressWarnings("PMD.CommentSize")
public class CriteriaCatalogController {

    /**
     * Use cases of the criteria.
     */
    private final CriteriaRubricService service;

    /**
     * Returns the catalog of criteria grouped by category, with typed parameters and what each
     * language can do with each criterion.
     * @param language optional language: when present, only the criteria that apply to it are listed
     * @return the catalog
     */
    @GetMapping("/criteria-catalog")
    @Operation(summary = "Catalog of configurable criteria", description = "Closed catalog grouped by category. "
            + "Every criterion has a stable id, texts in Spanish, typed parameters with limits and defaults, and "
            + "its support per language (APPLICABLE, PARTIAL or NOT_APPLICABLE with the reason). With "
            + "language, criteria that do not apply to it are left out.")
    public CriteriaCatalogResponse catalog(@Parameter(description = "JAVA, JAVASCRIPT or TYPESCRIPT")
            @RequestParam(name = "language", required = false) ProgrammingLanguage language) {
        return service.catalog(language);
    }

    /**
     * Returns the level presets (introductory, intermediate, advanced) adapted to a language.
     * @param language the language of the rubric
     * @param challengeId the challenge whose stack or composition decides the extra presets, or null
     * @param authentication the authenticated professor
     * @return the presets, each one a valid, normalized rubric
     */
    @GetMapping("/criteria-presets")
    @Operation(summary = "Level presets of the criteria block", description = "Three ready-made rubrics, "
            + "already adapted to the language: the criteria that do not apply to it are left out and the "
            + "thresholds are set. Each one comes validated, with its effective weights.")
    public CriteriaPresetsResponse presets(@Parameter(description = "JAVA, JAVASCRIPT or TYPESCRIPT", required = true)
            @RequestParam(name = "language") ProgrammingLanguage language,
            @Parameter(description = "Challenge whose stack or composition decides the extra presets; optional")
            @RequestParam(name = "challenge_id", required = false) String challengeId,
            @Parameter(hidden = true) Authentication authentication) {
        return service.presets(language, challengeId, authentication == null ? null : authentication.getName());
    }
}
