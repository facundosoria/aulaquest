package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanViews;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanSimulationViews;
import ar.edu.utn.frc.tup.p4.dtos.LlmGradingPromptApprovalRequest;
import ar.edu.utn.frc.tup.p4.services.GradingPlanAuthoringService;
import ar.edu.utn.frc.tup.p4.services.GradingPlanPromptDraftService;
import ar.edu.utn.frc.tup.p4.services.GradingPlanPromptService;
import ar.edu.utn.frc.tup.p4.services.GradingPlanSimulationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Creator authoring and prompt review; a runnable candidate becomes active automatically. */
@RestController
@RequestMapping("${app.api.private-path}/challenges/{challenge_id}/grading-plan")
@RequirePerson
@RequirePermission(value = "practical-challenge.rubric.read", legacyRoles = {"PROFESSOR"})
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class GradingPlanController {
    /** Shared snake_case route parameter. */
    private static final String CHALLENGE_ID = "challenge_id";
    /** Legacy professor role retained during the authorization rollout. */
    private static final String PROFESSOR_ROLE = "PROFESSOR";
    /** Authorized immutable authoring use cases. */
    private final GradingPlanAuthoringService service;
    /** Exact private plan prompt previews and acknowledgements. */
    private final GradingPlanPromptService promptService;
    /** Side-effect-free preview of a plan's grade. */
    private final GradingPlanSimulationService simulationService;
    /** Side-effect-free render of the prompts of an unsaved plan. */
    private final GradingPlanPromptDraftService promptDraftService;

    /**
     * Reads separate candidate/active selections, without implicit defaults.
     * @param challengeId owning challenge
     * @param authentication authenticated creator
     * @return private no-store view
     */
    @GetMapping
    @Operation(summary = "Read the creator's canonical grading plan")
    public ResponseEntity<GradingPlanViews.Authoring> read(@PathVariable(CHALLENGE_ID) String challengeId,
            @Parameter(hidden = true) Authentication authentication) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.read(challengeId, authentication.getName()));
    }

    /**
     * Replaces a candidate with a checked precondition and normalized defaults.
     * @param challengeId owning challenge
     * @param request complete authored content
     * @param authentication authenticated creator
     * @return saved no-store view; no inference is invoked
     */
    @RequirePerson
    @RequirePermission(value = "practical-challenge.rubric.write", legacyRoles = {PROFESSOR_ROLE})
    @PutMapping
    @Operation(summary = "Save a canonical grading plan candidate", description = "Creator only. All item weights total 100. "
            + "Priority orders every evaluation; minima never skip criteria. The saved version becomes the active one "
            + "when none of its AI criteria has an unapproved prompt (a plan without AI criteria always qualifies); "
            + "otherwise it stays the candidate and pending_prompt_item_ids lists the prompts to approve. "
            + "Attempts already opened keep the version they were pinned to.")
    public ResponseEntity<GradingPlanViews.Authoring> save(@PathVariable(CHALLENGE_ID) String challengeId,
            @Valid @RequestBody GradingPlanViews.WriteRequest request, @Parameter(hidden = true) Authentication authentication) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(service.save(challengeId, authentication.getName(), request));
    }

    /**
     * Previews the grade of an unsaved plan for hypothetical per-criterion results.
     * @param challengeId owning challenge
     * @param request plan being edited and the hypothetical cases
     * @param authentication authenticated creator
     * @return no-store calculator outcome; nothing is persisted, executed, inferred or awarded
     */
    @PostMapping("/simulations")
    @Operation(operationId = "simulateGradingPlan", summary = "Simulate a grading plan for hypothetical criterion results",
            description = "Creator only. "
            + "Validates the unsaved document exactly like the save and runs the real calculator over the supplied "
            + "state and score of every item. Nothing is saved, no code is executed, no model is called (AI criteria "
            + "take the supplied score, no prompt approval needed) and no XP is computed.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Calculator outcome per case, in request order",
                    content = @Content(schema = @Schema(implementation = GradingPlanSimulationViews.Response.class))),
            @ApiResponse(responseCode = "400", description = "Invalid document, incompatible challenge or a case that "
                    + "does not match the plan (field-level errors)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "404", description = "Challenge missing or owned by another professor",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))})
    public ResponseEntity<GradingPlanSimulationViews.Response> simulate(@PathVariable(CHALLENGE_ID) String challengeId,
            @Valid @RequestBody GradingPlanSimulationViews.Request request,
            @Parameter(hidden = true) Authentication authentication) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(simulationService.simulate(challengeId, authentication.getName(), request));
    }

    /**
     * Renders the prompts an unsaved plan would send, so they are read before saving.
     * @param challengeId owning challenge
     * @param request plan being edited
     * @param authentication authenticated creator
     * @return no-store prompt of each AI criterion; nothing is persisted, approved or inferred
     */
    @RequirePerson
    @RequirePermission(value = "practical-challenge.rubric.write", legacyRoles = {PROFESSOR_ROLE})
    @PostMapping("/prompt-previews")
    @Operation(operationId = "previewGradingPlanPrompts", summary = "Preview the prompts of an unsaved grading plan",
            description = "Creator only. Renders, for every AI criterion of the unsaved document, the prompt the saved plan "
            + "will ask to approve. Nothing is saved, approved or sent to a model.")
    public ResponseEntity<List<GradingPlanViews.PromptDraft>> promptPreviews(@PathVariable(CHALLENGE_ID) String challengeId,
            @Valid @RequestBody GradingPlanViews.PromptDraftRequest request,
            @Parameter(hidden = true) Authentication authentication) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(promptDraftService.previews(challengeId, authentication.getName(), request));
    }

    /**
     * Reads only the original plan's private per-criterion prompts.
     * @param challengeId owning challenge
     * @param planId exact saved plan
     * @param authentication authenticated creator
     * @return no-store previews, never a model invocation
     */
    @GetMapping("/versions/{plan_version_id}/prompts")
    @Operation(summary = "Preview a saved plan's private LLM criterion prompts")
    public ResponseEntity<List<GradingPlanViews.Prompt>> prompts(@PathVariable(CHALLENGE_ID) String challengeId,
            @PathVariable("plan_version_id") UUID planId, @Parameter(hidden = true) Authentication authentication) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(promptService.previews(challengeId, authentication.getName(), planId));
    }

    /**
     * Approves every prompt of a saved plan that still waits, in one transaction.
     * @param challengeId owning challenge
     * @param planId exact saved plan
     * @param authentication authenticated creator
     * @return plan state after the approvals, with the candidate active when it became runnable
     */
    @RequirePerson
    @RequirePermission(value = "practical-challenge.rubric.write", legacyRoles = {PROFESSOR_ROLE})
    @PutMapping("/versions/{plan_version_id}/prompts/approval")
    @Operation(operationId = "approveGradingPlanPrompts", summary = "Approve every pending prompt of a saved plan",
            description = "Creator only. Approves, in one transaction, the prompt of every AI criterion of the exact "
            + "saved plan that still waits, binding each approval to the rendered prompt of its item. When this leaves "
            + "the current candidate with every prompt approved, that candidate becomes the active version. Idempotent; "
            + "never calls a model or alters attempts already opened.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Plan state after the approvals",
                    content = @Content(schema = @Schema(implementation = GradingPlanViews.Authoring.class))),
            @ApiResponse(responseCode = "403", description = "Caller cannot edit this challenge",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "404", description = "Challenge or plan missing, or owned by another professor",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))})
    public ResponseEntity<GradingPlanViews.Authoring> approveAll(@PathVariable(CHALLENGE_ID) String challengeId,
            @PathVariable("plan_version_id") UUID planId, @Parameter(hidden = true) Authentication authentication) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(promptService.approveAll(challengeId, authentication.getName(), planId));
    }

    /**
     * Acknowledges an exact plan criterion without selecting any evaluator.
     * @param challengeId owning challenge
     * @param planId original saved plan
     * @param itemId original criterion
     * @param request displayed rubric identity and fingerprint
     * @param authentication authenticated creator
     * @return idempotent private acknowledgement
     */
    @PutMapping("/versions/{plan_version_id}/items/{item_id}/prompt/approval")
    @Operation(summary = "Approve an exact plan criterion prompt", description = "Never calls a model. When this approval "
            + "leaves the current candidate with every AI prompt approved, the candidate becomes the active version.")
    public ResponseEntity<GradingPlanViews.Prompt> approve(@PathVariable(CHALLENGE_ID) String challengeId,
            @PathVariable("plan_version_id") UUID planId, @PathVariable("item_id") String itemId,
            @Valid @RequestBody LlmGradingPromptApprovalRequest request, @Parameter(hidden = true) Authentication authentication) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(promptService.approve(challengeId, authentication.getName(), planId, itemId, request));
    }
}
