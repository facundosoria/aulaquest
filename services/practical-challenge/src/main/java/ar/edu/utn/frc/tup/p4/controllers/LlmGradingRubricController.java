package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.config.CallerRoles;
import ar.edu.utn.frc.tup.p4.dtos.LlmGradingCriteriaResponse;
import ar.edu.utn.frc.tup.p4.dtos.LlmGradingPromptApprovalRequest;
import ar.edu.utn.frc.tup.p4.dtos.LlmGradingPromptResponse;
import ar.edu.utn.frc.tup.p4.dtos.LlmGradingEvaluatorRequest;
import ar.edu.utn.frc.tup.p4.dtos.LlmGradingEvaluatorResponse;
import ar.edu.utn.frc.tup.p4.dtos.LlmGradingRubricRequest;
import ar.edu.utn.frc.tup.p4.dtos.LlmGradingRubricResponse;
import ar.edu.utn.frc.tup.p4.services.LlmGradingRubricMapper;
import ar.edu.utn.frc.tup.p4.services.LlmGradingRubricService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Authoring and authenticated public criteria reads, without activating LLM grading or exposing domain records. */
@RestController
@RequestMapping("${app.api.private-path}")
@RequirePerson
@RequirePermission(value = "practical-challenge.rubric.read", legacyRoles = {"PROFESSOR"})
@RequiredArgsConstructor
@ApiResponses({@ApiResponse(responseCode = "200", description = "Rubric content or public criteria"),
        @ApiResponse(responseCode = "204", description = "No rubric was selected; no version is created by reading"),
        @ApiResponse(responseCode = "400", description = "Invalid rubric content or unsupported challenge type"),
        @ApiResponse(responseCode = "401", description = "Authentication required"),
        @ApiResponse(responseCode = "403", description = "Caller role or resource access denied"),
        @ApiResponse(responseCode = "409", description = "The current grading prompt needs review or approval"),
        @ApiResponse(responseCode = "404", description = "Resource missing or hidden from the caller")})
@SuppressWarnings("PMD.CommentSize")
public class LlmGradingRubricController {

    /** Legacy professor role retained during authorization rollout. */
    private static final String PROFESSOR_ROLE = "PROFESSOR";

    /** Path variable of the owning challenge. */
    private static final String CHALLENGE_ID = "challenge_id";

    /** Authorizes resources and projects only the intended audience's fields. */
    private final LlmGradingRubricService service;

    /** Supplies an editable template without writing any configuration. */
    private final LlmGradingRubricMapper mapper;

    /**
     * Returns starting content for teacher customization, not an implicit selected version.
     * @return a complete authoring request body
     */
    @GetMapping("/llm-grading-rubric-template")
    @Operation(summary = "Read the editable default LLM rubric", description = "Professor only. Creates no version and does not enable AI.")
    public LlmGradingRubricRequest template() {
        return mapper.template();
    }

    /**
     * Reads private authoring configuration.
     * @param challengeId owning challenge
     * @param authentication authenticated professor
     * @return selected version, or no content when unconfigured
     */
    @GetMapping("/challenges/{challenge_id}/llm-grading-rubric")
    @Operation(summary = "Read the creator's LLM rubric", description = "Creator professor only. Includes private instruction sections.")
    public ResponseEntity<LlmGradingRubricResponse> authoring(@PathVariable(CHALLENGE_ID) String challengeId,
            @Parameter(hidden = true) Authentication authentication) {
        return service.authoring(challengeId, authentication.getName()).map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    /**
     * Replaces authored content without changing any earlier attempt's snapshot.
     * @param challengeId owning challenge
     * @param request complete criteria and private sections
     * @param authentication authenticated creator professor
     * @return exact selected immutable configuration
     */
    @RequirePerson
    @RequirePermission(value = "practical-challenge.rubric.write", legacyRoles = {PROFESSOR_ROLE})
    @PutMapping("/challenges/{challenge_id}/llm-grading-rubric")
    @Operation(summary = "Save the challenge LLM rubric", description = "Creator professor only. Weights total exactly 100. "
            + "Send instruction_sections explicitly, including [] to clear guidance. Does not enable AI grading.")
    public LlmGradingRubricResponse select(@PathVariable(CHALLENGE_ID) String challengeId,
            @Valid @RequestBody LlmGradingRubricRequest request, @Parameter(hidden = true) Authentication authentication) {
        return service.select(challengeId, authentication.getName(), request);
    }

    /**
     * Reads private instructions and rubric data with future submission placeholders.
     * @param challengeId owning challenge
     * @param authentication authenticated creator professor
     * @return preview or no content before the first save
     */
    @GetMapping("/challenges/{challenge_id}/llm-grading-rubric/prompt")
    @Operation(summary = "Preview the saved grading prompt", description = "Creator professor only. Includes private guidance. "
            + "Student submission and sandbox evidence are placeholders. Does not call a model or approve anything.")
    public ResponseEntity<LlmGradingPromptResponse> prompt(@PathVariable(CHALLENGE_ID) String challengeId,
            @Parameter(hidden = true) Authentication authentication) {
        return service.prompt(challengeId, authentication.getName())
                .map(body -> ResponseEntity.ok().header("Cache-Control", "no-store").body(body))
                .orElseGet(() -> ResponseEntity.noContent().header("Cache-Control", "no-store").build());
    }

    /**
     * Records explicit acknowledgement of exactly what the creator previewed.
     * @param challengeId owning challenge
     * @param request reviewed identity and hash
     * @param authentication authenticated creator professor
     * @return approved preview, preserving first acknowledgement on retries
     */
    @PutMapping("/challenges/{challenge_id}/llm-grading-rubric/prompt/approval")
    @ApiResponse(responseCode = "409", description = "Preview is stale or the current prompt requires approval")
    @Operation(summary = "Approve an exact saved grading prompt", description = "Creator professor only. Requires the version and "
            + "preview_sha256 returned by preview. Idempotent; does not select LLM or alter existing attempts.")
    public ResponseEntity<LlmGradingPromptResponse> approvePrompt(@PathVariable(CHALLENGE_ID) String challengeId,
            @Valid @RequestBody LlmGradingPromptApprovalRequest request,
            @Parameter(hidden = true) Authentication authentication) {
        return ResponseEntity.ok().header("Cache-Control", "no-store")
                .body(service.approvePrompt(challengeId, authentication.getName(), request));
    }

    /**
     * Reads the evaluator configured for new attempts.
     * @param challengeId owning challenge
     * @param authentication authenticated professor
     * @return effective selection
     */
    @GetMapping("/challenges/{challenge_id}/llm-grading-evaluator")
    @Operation(summary = "Read the challenge grading evaluator",
            description = "Creator or authorized professor. INTERNAL by default; does not resolve course permission.")
    public LlmGradingEvaluatorResponse evaluator(@PathVariable(CHALLENGE_ID) String challengeId,
            @Parameter(hidden = true) Authentication authentication) {
        return service.evaluator(challengeId, authentication.getName());
    }

    /**
     * Selects the evaluator for new attempts. Existing attempts keep the evaluator they pinned.
     * @param challengeId owning challenge
     * @param request explicit INTERNAL or LLM selection
     * @param authentication authenticated creator professor
     * @return effective selection
     */
    @RequirePerson
    @RequirePermission(value = "practical-challenge.rubric.write", legacyRoles = {PROFESSOR_ROLE})
    @PutMapping("/challenges/{challenge_id}/llm-grading-evaluator")
    @Operation(summary = "Select the challenge grading evaluator",
            description = "Creator professor only. LLM requires configured rubric content and an approved current prompt. "
                    + "Never calls a model, overrides course AI permission or reselects an existing attempt.")
    public LlmGradingEvaluatorResponse selectEvaluator(@PathVariable(CHALLENGE_ID) String challengeId,
            @Valid @RequestBody LlmGradingEvaluatorRequest request, @Parameter(hidden = true) Authentication authentication) {
        return service.selectEvaluator(challengeId, authentication.getName(), request.evaluator());
    }

    /**
     * Reads public criteria before an attempt begins, under the existing challenge read policy.
     * @param challengeId owning challenge
     * @param authentication authenticated student or professor
     * @return selected public criteria, or no content when unconfigured
     */
    @RequirePerson
    @RequirePermission(value = "practical-challenge.challenge.read", legacyRoles = {PROFESSOR_ROLE, "STUDENT"})
    @GetMapping("/challenges/{challenge_id}/llm-grading-rubric/criteria")
    @Operation(summary = "Read public LLM grading criteria", description = "Authenticated challenge reader. "
            + "Returns current criteria and weights only, never private instructions or platform prompt identity.")
    public ResponseEntity<LlmGradingCriteriaResponse> criteria(@PathVariable(CHALLENGE_ID) String challengeId,
            @Parameter(hidden = true) Authentication authentication) {
        return service.criteria(challengeId, authentication.getName(), CallerRoles.isStudentOnly(authentication))
                .map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    /**
     * Reads expectations fixed when an attempt was inserted, even after later teacher edits.
     * @param attemptId attempt to read
     * @param authentication authenticated student or professor
     * @return pinned public criteria, or no content when the attempt had no selected rubric
     */
    @RequirePerson
    @RequirePermission(value = "practical-challenge.challenge.read", legacyRoles = {PROFESSOR_ROLE, "STUDENT"})
    @GetMapping("/attempts/{attempt_id}/llm-grading-rubric/criteria")
    @Operation(summary = "Read an attempt's pinned LLM criteria", description = "Student owner or assigned teacher. "
            + "Returns only the original criteria snapshot, without latest-version fallback or private instructions.")
    public ResponseEntity<LlmGradingCriteriaResponse> attemptCriteria(@PathVariable("attempt_id") String attemptId,
            @Parameter(hidden = true) Authentication authentication) {
        return service.attemptCriteria(attemptId, authentication.getName(), CallerRoles.isStudentOnly(authentication))
                .map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }
}
