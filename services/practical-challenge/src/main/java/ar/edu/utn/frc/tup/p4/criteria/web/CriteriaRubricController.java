package ar.edu.utn.frc.tup.p4.criteria.web;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.criteria.spec.RubricCodec;
import ar.edu.utn.frc.tup.p4.criteria.spec.RubricDocument;
import ar.edu.utn.frc.tup.p4.dtos.ChallengeComponentsResponse;
import ar.edu.utn.frc.tup.p4.dtos.EvaluationRubricResponse;
import ar.edu.utn.frc.tup.p4.dtos.RubricValidationResponse;
import ar.edu.utn.frc.tup.p4.services.CriteriaRubricService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import lombok.RequiredArgsConstructor;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Authoring of a rubric as a document in JSON or YAML: dry run, publication of a new immutable
 * version, and export of the version a challenge has now.
 */
@RestController
@RequestMapping("${app.api.private-path}")
@RequirePerson
@RequirePermission(value = "practical-challenge.rubric.read", legacyRoles = {"PROFESSOR"})
@RequiredArgsConstructor
@ApiResponses({@ApiResponse(responseCode = "200", description = "Normalized rubric or stored rubric"),
        @ApiResponse(responseCode = "401", description = "Authentication required"),
        @ApiResponse(responseCode = "403", description = "PROFESSOR role required"),
        @ApiResponse(responseCode = "404", description = "Challenge missing or owned by another professor"),
        @ApiResponse(responseCode = "422", description = "The rubric has problems; errors lists each one with the "
                + "path of its field")})
@SuppressWarnings({"PMD.AvoidDuplicateLiterals", "PMD.AvoidLiteralsInIfCondition", "PMD.CommentSize"})
public class CriteriaRubricController {

    /**
     * Media types that carry a YAML document.
     */
    private static final String[] YAML_TYPES = {"application/yaml", "application/x-yaml", "text/yaml"};

    /**
     * Example document, shared by the operations.
     */
    private static final String EXAMPLE = """
            schema_version: 1
            language: JAVA
            base:
              preset_name: introductory
              preset_version: 1
              weights: {correctness: 60, performance: 0, complexity: 0, style: 0}
              correctness_threshold: 50
            criteria:
              block_weight: 40
              pending_policy: HOLD
              items:
                - criterion_id: project_structure
                  importance: HIGH
                  params: {required_files: ["README.md"], forbidden_files: ["target/"]}
            """;

    /**
     * Use cases of the criteria.
     */
    private final CriteriaRubricService service;

    /**
     * Validates a rubric document without saving anything.
     * @param body the document, as JSON or YAML
     * @param contentType the content type of the request
     * @param challengeId optional challenge whose type and language decide the catalog; absent keeps the legacy dry run
     * @param authentication the authenticated professor
     * @return the normalized rubric and the weights the engine will really use
     */
    @PostMapping(value = "/evaluation-rubric/validate", consumes = {MediaType.APPLICATION_JSON_VALUE,
            "application/yaml", "application/x-yaml", "text/yaml"})
    @Operation(summary = "Dry run of a rubric document", description = "Accepts the document as JSON or YAML "
            + "(Content-Type application/json or application/yaml) and answers the normalized rubric, with the "
            + "defaults filled in and the effective weights, without saving. When challenge_id names a challenge "
            + "the caller may see, the document is judged with the catalog and language of that challenge, the same "
            + "rule the publication applies. If the rubric has problems the answer is a 422 Problem Details whose "
            + "errors list every problem with the path of its field.")
    public RubricValidationResponse validate(@io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
            content = @Content(examples = @ExampleObject(name = "YAML", value = EXAMPLE))) @RequestBody String body,
            @Parameter(hidden = true) @org.springframework.web.bind.annotation.RequestHeader(
                    name = "Content-Type", required = false) String contentType,
            @Parameter(description = "Challenge whose type and language decide the rubric catalog; optional")
            @RequestParam(name = "challenge_id", required = false) String challengeId,
            @Parameter(hidden = true) Authentication authentication) {
        return service.validate(body, formatOf(contentType), challengeId, authentication.getName());
    }

    /**
     * The components of the challenge a criterion can be pointed at.
     * @param challengeId the challenge
     * @param authentication the authenticated professor
     * @return the components with their language and the criteria that apply to each
     */
    @GetMapping("/challenges/{challenge_id}/evaluation-rubric/components")
    @Operation(summary = "Components a criterion can be pointed at", description = "For a composed challenge, "
            + "the components of its composition with the language each is measured with and the criteria that "
            + "apply to it. A challenge without composition has none, and its rubric does not change.")
    public ChallengeComponentsResponse components(@PathVariable("challenge_id") String challengeId,
            Authentication authentication) {
        return service.components(challengeId, authentication.getName());
    }

    /**
     * Exports the rubric a challenge has now.
     * @param challengeId the challenge
     * @param format json (default) or yaml
     * @param authentication the authenticated professor
     * @return the document, with every default filled in
     */
    @GetMapping("/challenges/{challenge_id}/evaluation-rubric/document")
    @Operation(summary = "Export the rubric document of a challenge", description = "The rubric the challenge has "
            + "now, as JSON (default) or YAML (format=yaml). It can be edited and sent back to the PUT of the "
            + "same path.")
    public ResponseEntity<Object> export(@PathVariable("challenge_id") String challengeId,
            @RequestParam(name = "format", defaultValue = "json") String format,
            @Parameter(hidden = true) Authentication authentication) {
        RubricDocument document = service.current(challengeId, authentication.getName());
        if ("yaml".equalsIgnoreCase(format)) {
            return ResponseEntity.ok().contentType(MediaType.parseMediaType("application/yaml"))
                    .body(service.yaml(document));
        }
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(service.tree(document));
    }

    /**
     * Publishes a document as the new immutable version of the rubric of a challenge.
     * @param challengeId the challenge
     * @param body the document, as JSON or YAML
     * @param contentType the content type of the request
     * @param authentication the authenticated professor
     * @return the stored rubric, with its criteria and effective weights
     */
    @RequirePerson
    @RequirePermission(value = "practical-challenge.rubric.write", legacyRoles = {"PROFESSOR"})
    @PutMapping(value = "/challenges/{challenge_id}/evaluation-rubric/document", consumes = {
            MediaType.APPLICATION_JSON_VALUE, "application/yaml", "application/x-yaml", "text/yaml"})
    @Operation(summary = "Publish the rubric document of a challenge", description = "Validates the document "
            + "like the dry run and stores a new immutable version; an equivalent document reuses the current "
            + "version. It changes new attempts only. Creator professor only.")
    public EvaluationRubricResponse publish(@PathVariable("challenge_id") String challengeId,
            @RequestBody String body,
            @Parameter(hidden = true) @org.springframework.web.bind.annotation.RequestHeader(
                    name = "Content-Type", required = false) String contentType,
            @Parameter(hidden = true) Authentication authentication) {
        return service.publish(challengeId, authentication.getName(), body, formatOf(contentType));
    }

    private RubricCodec.Format formatOf(String contentType) {
        String type = contentType == null ? "" : contentType.toLowerCase(java.util.Locale.ROOT);
        for (String yaml : YAML_TYPES) {
            if (type.startsWith(yaml)) {
                return RubricCodec.Format.YAML;
            }
        }
        return RubricCodec.Format.JSON;
    }
}
