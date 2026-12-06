package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.dtos.GradingRecalculationViews.CreateRequest;
import ar.edu.utn.frc.tup.p4.dtos.GradingRecalculationViews.OutcomeView;
import ar.edu.utn.frc.tup.p4.dtos.GradingRecalculationViews.PinnedVersionView;
import ar.edu.utn.frc.tup.p4.dtos.GradingRecalculationViews.PreviewResponse;
import ar.edu.utn.frc.tup.p4.dtos.GradingRecalculationViews.ProblemView;
import ar.edu.utn.frc.tup.p4.dtos.GradingRecalculationViews.RecalculationResponse;
import ar.edu.utn.frc.tup.p4.dtos.GradingRecalculationViews.ResolveRequest;
import ar.edu.utn.frc.tup.p4.entities.GradingRecalculationEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingRecalculationItemEntity;
import ar.edu.utn.frc.tup.p4.services.GradingRecalculationService;
import ar.edu.utn.frc.tup.p4.services.GradingRecalculationService.Preview;
import ar.edu.utn.frc.tup.p4.services.GradingRecalculationService.Recalculation;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;

import lombok.RequiredArgsConstructor;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;

import java.util.List;
import java.util.UUID;

/**
 * Bulk grade recalculation of a challenge row, for its creator only (challenge-pools.md, section 7.3). The grades
 * are recalculated from the accepted item results, with no code execution and no LLM call.
 */
@RestController
@RequestMapping("${app.api.private-path}")
@RequirePerson
@RequirePermission(value = "practical-challenge.rubric.read", legacyRoles = {"PROFESSOR"})
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class GradingRecalculationController {

    /** Shared snake_case route parameter of the challenge row. */
    private static final String CHALLENGE_ID = "challenge_id";

    /** Shared snake_case route parameter of the recalculation. */
    private static final String RECALCULATION_ID = "id";

    /** Shared snake_case route parameter of the attempt. */
    private static final String ATTEMPT_ID = "attempt_id";

    /** Documented 404 of a challenge the caller cannot see, the same answer as an unknown one. */
    private static final String CHALLENGE_NOT_VISIBLE = "The challenge does not exist or is not visible to the caller";

    /** Documented 403 of a challenge the caller may see but not edit. */
    private static final String EDIT_FORBIDDEN = "PRACTICAL_CHALLENGE_EDIT_FORBIDDEN: the caller may not edit the "
            + "challenge; only its creator, or a professor or coordinator of its course cohort, may";

    /** Use case of the recalculation. */
    private final GradingRecalculationService service;

    /**
     * Shows how many attempts a recalculation would change and why it would be refused, without changing anything.
     * @param challengeId the challenge row
     * @param planVersionId the active plan version to preview
     * @param authentication the creator
     * @return the affected attempts and the problems
     */
    @GetMapping("/challenges/{" + CHALLENGE_ID + "}/grading-recalculations/preview")
    @Operation(summary = "Preview a bulk grade recalculation")
    @ApiResponses({
            @ApiResponse(responseCode = "404", description = CHALLENGE_NOT_VISIBLE),
            @ApiResponse(responseCode = "403", description = EDIT_FORBIDDEN)})
    public ResponseEntity<PreviewResponse> preview(@PathVariable(CHALLENGE_ID) String challengeId,
            @RequestParam("plan_version_id") UUID planVersionId,
            @Parameter(hidden = true) Authentication authentication) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(view(service.preview(challengeId, planVersionId, authentication.getName())));
    }

    /**
     * Recalculates the published automatic attempts of a challenge row with the active plan version.
     * @param challengeId the challenge row
     * @param request the plan version and the reason
     * @param authentication the creator
     * @return the completed recalculation
     */
    @RequirePerson
    @RequirePermission(value = "practical-challenge.rubric.write", legacyRoles = {"PROFESSOR"})
    @PostMapping("/challenges/{" + CHALLENGE_ID + "}/grading-recalculations")
    @Operation(summary = "Start a bulk grade recalculation")
    @ApiResponses({
            @ApiResponse(responseCode = "404", description = CHALLENGE_NOT_VISIBLE),
            @ApiResponse(responseCode = "403", description = EDIT_FORBIDDEN)})
    public ResponseEntity<RecalculationResponse> recalculate(@PathVariable(CHALLENGE_ID) String challengeId,
            @Valid @RequestBody CreateRequest request, @Parameter(hidden = true) Authentication authentication) {
        Recalculation recalculation = service.recalculate(challengeId, request.planVersionId(), request.reason(),
                authentication.getName());
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(view(recalculation));
    }

    /**
     * Reads a recalculation and its outcomes.
     * @param id the recalculation
     * @param authentication the creator
     * @return the recalculation
     */
    @GetMapping("/grading-recalculations/{" + RECALCULATION_ID + "}")
    @Operation(summary = "Read a bulk grade recalculation")
    public ResponseEntity<RecalculationResponse> find(@PathVariable(RECALCULATION_ID) UUID id,
            @Parameter(hidden = true) Authentication authentication) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(view(service.find(id, authentication.getName())));
    }

    /**
     * Decides a conflict: keep the manual grade, or take the recalculated one as a new revision.
     * @param id the recalculation
     * @param attemptId the conflicting attempt
     * @param request the decision
     * @param authentication the creator
     * @return the resolved outcome
     */
    @RequirePerson
    @RequirePermission(value = "practical-challenge.rubric.write", legacyRoles = {"PROFESSOR"})
    @PostMapping("/grading-recalculations/{" + RECALCULATION_ID + "}/items/{" + ATTEMPT_ID + "}/resolution")
    @Operation(summary = "Resolve a conflict of a bulk grade recalculation")
    @ApiResponse(responseCode = "409", description = "The attempt grade changed after the recalculation; "
            + "the response code is PRACTICAL_GRADING_RECALCULATION_ITEM_STALE")
    public ResponseEntity<OutcomeView> resolve(@PathVariable(RECALCULATION_ID) UUID id,
            @PathVariable(ATTEMPT_ID) String attemptId, @Valid @RequestBody ResolveRequest request,
            @Parameter(hidden = true) Authentication authentication) {
        GradingRecalculationItemEntity item = service.resolve(id, attemptId, request.resolution(),
                authentication.getName());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(outcome(item));
    }

    private static PreviewResponse view(Preview preview) {
        List<PinnedVersionView> pinned = preview.pinnedVersions().stream()
                .map(version -> new PinnedVersionView(version.planVersionId(), version.attemptCount(),
                        version.problems().stream().map(problem -> new ProblemView(problem.itemId(),
                                problem.code().name(), problem.message())).toList()))
                .toList();
        return new PreviewResponse(preview.challengeId(), preview.planVersionId(), preview.affectedCount(),
                preview.compatible(), pinned);
    }

    private static RecalculationResponse view(Recalculation recalculation) {
        GradingRecalculationEntity header = recalculation.header();
        return new RecalculationResponse(header.getId(), header.getChallengeId(), header.getPlanVersionId(),
                header.getRequestedBy(), header.getReason(), header.getStatus(), header.getAffectedCount(),
                header.getAppliedCount(), header.getUnchangedCount(), header.getConflictCount(),
                header.getSkippedCount(), header.getCreatedAt(), header.getFinishedAt(),
                recalculation.outcomes().stream().map(GradingRecalculationController::outcome).toList());
    }

    private static OutcomeView outcome(GradingRecalculationItemEntity item) {
        return new OutcomeView(item.getKey().attemptId(), item.getStatus(), item.getSkipReason(),
                item.getBaseRevision(), item.getPreviousQuality(), item.getNewQuality(), item.getResolution(),
                item.getResolvedBy(), item.getResolvedAt());
    }
}
