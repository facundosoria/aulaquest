package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.GradingFeedbackResponse;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.config.CallerRoles;
import ar.edu.utn.frc.tup.p4.criteria.catalog.CriterionDescriptorMessages;
import ar.edu.utn.frc.tup.p4.criteria.catalog.DimensionDescriptions;
import ar.edu.utn.frc.tup.p4.dtos.CorrectionRequeueResponse;
import ar.edu.utn.frc.tup.p4.dtos.CorrectionResponse;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanViews;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.services.CorrectionQueryService;
import ar.edu.utn.frc.tup.p4.services.CorrectionRequeueService;

import lombok.RequiredArgsConstructor;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;

import org.springframework.http.HttpHeaders;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.stream.Collectors;

/**
 * Read endpoint of the stored correction of an attempt. A student reads only
 * their own attempt; a professor reads the attempts of a course they teach,
 * and another microservice (Motor's backup recovery path for a lost
 * {@code ChallengeCorrected} event) reads any.
 */
@RestController
@RequestMapping("${app.api.private-path}/attempts")
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public class AttemptCorrectionController {
    /** Legacy professor role retained during authorization rollout. */
    private static final String PROFESSOR_ROLE = "PROFESSOR";
    /** Legacy student role retained during authorization rollout. */
    private static final String STUDENT_ROLE = "STUDENT";
    /**
     * Status code of a successful read or requeue.
     */
    private static final String OK_CODE = "200";

    /**
     * Status code of a caller who does not teach the attempt course.
     */
    private static final String FORBIDDEN_CODE = "403";

    /**
     * Status code of a missing attempt or correction.
     */
    private static final String NOT_FOUND_CODE = "404";

    /**
     * Correction query service.
     */
    private final CorrectionQueryService service;

    /**
     * Puts a given-up correction back in the sandbox retry queue.
     */
    private final CorrectionRequeueService requeueService;

    /**
     * Sends the AI criteria that wait in the background again, now.
     */
    private final ar.edu.utn.frc.tup.p4.services.GradingPlanAiPendingService aiPending;

    /**
     * Finds the newest correction of an attempt.
     * @param attemptId the attempt id
     * @param authentication the caller; a student can only read their own attempts
     *        and a professor only attempts of a course they teach
     * @param language the requested Accept-Language value
     * @param response the HTTP response receiving the language cache header
     * @return the correction; while pending it has no quality nor feedback
     */
    @Operation(
            summary = "Read the correction of an attempt",
            description = "Returns published LLM grading feedback when present, otherwise the latest internal correction. "
                    + "LLM grade is under grading_feedback; internal quality, profile and verdict remain null for it. "
                    + "Internal corrections retain their feedback and weighted dimensions. No private drafts or test content. "
                    + "Requires the PROFESSOR, STUDENT or MS role; a student can only read their own attempt "
                    + "(another one answers 404), a professor only an attempt of a course they teach (another one "
                    + "answers 403 access-denied), and a service caller (Motor's backup recovery for a lost "
                    + "ChallengeCorrected event) can read any and also receives challengeVersionSha")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = OK_CODE,
                    description = "Successful operation",
                    content = @Content(schema = @Schema(implementation = CorrectionResponse.class))),
            @ApiResponse(
                    responseCode = FORBIDDEN_CODE,
                    description = "The professor is not an assigned teacher of the attempt's course (access-denied)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = NOT_FOUND_CODE,
                    description = "The attempt does not exist, is not the student's, or has no correction yet",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "500",
                    description = "Internal Server Error",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePermission(value = "practical-challenge.correction.read",
            legacyRoles = {PROFESSOR_ROLE, STUDENT_ROLE}, serviceScopes = {"practical-challenge.ping.read"})
    @GetMapping("/{attemptId}/correction")
    public CorrectionResponse findLatest(@PathVariable String attemptId,
                                         @Parameter(hidden = true) Authentication authentication,
                                         @org.springframework.web.bind.annotation.RequestHeader(
                                                 value = HttpHeaders.ACCEPT_LANGUAGE, required = false) String language,
                                         jakarta.servlet.http.HttpServletResponse response) {
        response.setHeader("Vary", HttpHeaders.ACCEPT_LANGUAGE);
        return localize(service.findLatest(attemptId, authentication.getName(), CallerRoles.isStudentOnly(authentication),
                CallerRoles.isMs(authentication)), language);
    }

    /**
     * Reads a bounded summary of stored evidence without reevaluation.
     * @param attemptId the authorized attempt identifier
     * @param authentication the authenticated caller and roles
     * @param language the requested Accept-Language value
     * @param response the HTTP response receiving the language cache header
     * @return the authorized read result
     */
    @RequirePermission(value = "practical-challenge.correction.read",
            legacyRoles = {PROFESSOR_ROLE, STUDENT_ROLE}, serviceScopes = {"practical-challenge.ping.read"})
    @GetMapping("/{attemptId}/correction/summary")
    @Operation(summary = "Read an authorized correction summary",
            description = "Returns up to three localized internal evidence items, or bounded published LLM guidance "
                    + "under grading_feedback without translating that prose or exposing comment arrays. "
                    + "No regrading. Private no-store response. See student-feedback-contract.md.")
    @ApiResponses({
            @ApiResponse(responseCode = OK_CODE, description = "Stored summary, including pending states"),
            @ApiResponse(responseCode = FORBIDDEN_CODE, description = "Unassigned professor",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = NOT_FOUND_CODE, description = "Missing or foreign attempt, or no correction",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "503", description = "Teaching membership cannot be confirmed",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    public ar.edu.utn.frc.tup.p4.dtos.CorrectionSummaryResponse summary(@PathVariable String attemptId,
            @Parameter(hidden = true) Authentication authentication,
            @org.springframework.web.bind.annotation.RequestHeader(value = HttpHeaders.ACCEPT_LANGUAGE, required = false)
            String language, jakarta.servlet.http.HttpServletResponse response) {
        response.setHeader("Vary", HttpHeaders.ACCEPT_LANGUAGE);
        return service.summary(attemptId, authentication.getName(), CallerRoles.isStudentOnly(authentication),
                CallerRoles.isMs(authentication), language);
    }

    /**
     * Reads a correction only within its authorized attempt.
     * @param attemptId the authorized attempt identifier
     * @param correctionId the stored correction identifier
     * @param authentication the authenticated caller and roles
     * @param language the requested Accept-Language value
     * @param response the HTTP response receiving the language cache header
     * @return the authorized read result
     */
    @RequirePermission(value = "practical-challenge.correction.read",
            legacyRoles = {PROFESSOR_ROLE, STUDENT_ROLE}, serviceScopes = {"practical-challenge.ping.read"})
    @GetMapping("/{attemptId}/corrections/{correctionId}")
    @Operation(summary = "Read an authorized stored correction by UUID",
            description = "Scopes the correction UUID to the authorized attempt. Accept-Language renders current ES/EN "
                    + "catalog text without regrading. Private no-store response. See student-feedback-contract.md.")
    @ApiResponses({
            @ApiResponse(responseCode = OK_CODE, description = "Stored correction detail"),
            @ApiResponse(responseCode = "400", description = "Invalid correction UUID"),
            @ApiResponse(responseCode = FORBIDDEN_CODE, description = "Unassigned professor",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = NOT_FOUND_CODE, description = "Missing or foreign attempt, or correction outside the attempt",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "503", description = "Teaching membership cannot be confirmed",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    public CorrectionResponse findById(@PathVariable String attemptId, @PathVariable java.util.UUID correctionId,
            @Parameter(hidden = true) Authentication authentication,
            @org.springframework.web.bind.annotation.RequestHeader(value = HttpHeaders.ACCEPT_LANGUAGE, required = false)
            String language, jakarta.servlet.http.HttpServletResponse response) {
        response.setHeader("Vary", HttpHeaders.ACCEPT_LANGUAGE);
        return localize(service.findById(attemptId, correctionId, authentication.getName(),
                CallerRoles.isStudentOnly(authentication), CallerRoles.isMs(authentication)), language);
    }

    /**
     * Puts a correction the sweeper gave up on back in the sandbox retry queue.
     * @param attemptId the attempt the correction belongs to
     * @param correctionId the correction to requeue
     * @param authentication the teacher who asks
     * @return the correction, waiting for the sandbox again
     */
    @Operation(summary = "Requeue a correction the sandbox never answered",
            description = "Returns to PARTIAL a correction that was given up (ERROR with reason RETRY_EXHAUSTED) "
                    + "because its hand-over never reached the sandbox (no sandbox run id), typically after a long "
                    + "outage: its retries restart from zero and the sweeper takes it again. A correction that already "
                    + "has a sandbox run (ERROR after a run in INTERNAL_ERROR, or given up) is reopened by asking the "
                    + "sandbox for a regrade of that run (it does not consume an attempt); if the sandbox refuses it "
                    + "the answer is 409 correction-not-requeueable-run-failed. "
                    + "Requires the PROFESSOR role and teaching the attempt course. Idempotent: repeating it while the "
                    + "correction is still waiting answers 200 with requeued=false. Any other state answers 409 "
                    + "correction-not-requeueable. When the correction finishes, Motor receives a new "
                    + "CHALLENGE_CORRECTED with the same correction_id (see engine.md).")
    @ApiResponses({
            @ApiResponse(responseCode = OK_CODE, description = "Requeued, or already waiting",
                    content = @Content(schema = @Schema(implementation = CorrectionRequeueResponse.class))),
            @ApiResponse(responseCode = FORBIDDEN_CODE, description = "The caller does not teach the attempt course (access-denied)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = NOT_FOUND_CODE, description = "Missing attempt, or correction outside the attempt",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "409", description = "The correction is not a requeueable ERROR "
                    + "(correction-not-requeueable), or the sandbox refused the regrade of its run (correction-not-requeueable-run-failed)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "503", description = "Teaching membership cannot be confirmed",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePerson
    @RequirePermission(value = "practical-challenge.correction.requeue", legacyRoles = {PROFESSOR_ROLE})
    @PostMapping("/{attemptId}/corrections/{correctionId}/requeue")
    public CorrectionRequeueResponse requeue(@PathVariable String attemptId, @PathVariable java.util.UUID correctionId,
            @Parameter(hidden = true) Authentication authentication) {
        return requeueService.requeue(attemptId, correctionId, authentication.getName());
    }

    /**
     * Asks that the AI criteria of an attempt that wait in the background, or wait for the teacher, be tried now.
     * @param attemptId the attempt whose AI criteria are retried
     * @param authentication the teacher who asks
     */
    @Operation(summary = "Retry the AI grading of an attempt now",
            description = "Makes due now the AI criteria of the attempt that are pending in the background or wait "
                    + "for the teacher after the automatic retries, so the next pass sends them again. When the AI "
                    + "answers, the published grade is rectified. Idempotent. Requires the PROFESSOR role and "
                    + "teaching the attempt course; an attempt of another organization answers 404.")
    @ApiResponses({
            @ApiResponse(responseCode = "202", description = "The retry was scheduled, or there was nothing to retry"),
            @ApiResponse(responseCode = FORBIDDEN_CODE, description = "The caller does not teach the attempt course (access-denied)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = NOT_FOUND_CODE, description = "Missing attempt, or an attempt of another organization",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "503", description = "Teaching membership cannot be confirmed",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePerson
    @RequirePermission(value = "practical-challenge.correction.requeue", legacyRoles = {PROFESSOR_ROLE})
    @org.springframework.web.bind.annotation.ResponseStatus(org.springframework.http.HttpStatus.ACCEPTED)
    @PostMapping("/{attemptId}/ai-grading/retry")
    public void retryAiGrading(@PathVariable String attemptId, @Parameter(hidden = true) Authentication authentication) {
        aiPending.retryNow(attemptId, authentication.getName());
    }

    private CorrectionResponse localize(CorrectionResponse result, String language) {
        if (result.getFeedbackItems() != null && !result.getFeedbackItems().isEmpty()) {
            result.setFeedbackItems(ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackLocalizer
                    .localize(result.getFeedbackItems(), language));
            result.setFeedback(result.getFeedbackItems().stream()
                    .map(ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem::message).toList());
        }
        if (result.getDimensions() != null) {
            var rubric = result.getRubric();
            result.getDimensions().forEach(dimension -> {
                var evidence = dimension.getEvidence();
                if (evidence != null && evidence.issues() != null) {
                    dimension.setEvidence(new ar.edu.utn.frc.tup.p4.dtos.DimensionEvidence(null,
                            ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackLocalizer.localize(evidence.issues(), language),
                            evidence.testsPassed(), evidence.testsTotal(), evidence.failedCases(),
                            evidence.avgExecutionTimeMs(), evidence.avgRamKb(), evidence.timedOutCount(),
                            evidence.hiddenFailedCases(), evidence.hiddenResultCounts(), evidence.suites(),
                            evidence.components(), evidence.cyclomaticComplexity(), evidence.maxNestingDepth(),
                            evidence.issueCount()));
                }
                dimension.setDescription(DimensionDescriptions.describe(dimension.getDimension(),
                        dimension.getWeight(), rubric, language));
            });
        }
        localizeGradingPlan(result, language);
        return result;
    }

    private static void localizeGradingPlan(CorrectionResponse result, String language) {
        var plan = result.getGradingPlan();
        if (plan == null || plan.items() == null) {
            return;
        }
        var feedback = result.getGradingFeedback();
        var content = feedback == null ? null : feedback.content();
        var guidanceByCriterion = content == null || content.criteria() == null
                ? Map.<String, String>of()
                : content.criteria().stream()
                        .filter(criterion -> criterion.scoringGuidance() != null)
                        .collect(Collectors.toMap(
                                GradingFeedbackResponse.Criterion::criterionId,
                                GradingFeedbackResponse.Criterion::scoringGuidance,
                                (first, second) -> first));
        String storedLanguage = content == null ? null : content.language();
        var localizedItems = plan.items().stream().map(item -> localizePlanItem(
                item, language, guidanceByCriterion, storedLanguage)).toList();
        result.setGradingPlan(new GradingPlanViews.Result(
                plan.planVersionId(), plan.automaticGrade(), plan.suggestedPass(),
                plan.failedMinimumItemIds(), localizedItems, plan.typeGateMet(), plan.provisional()));
    }

    private static GradingPlanViews.ItemResult localizePlanItem(GradingPlanViews.ItemResult item, String language,
            Map<String, String> guidanceByCriterion, String storedLanguage) {
        if (item.source() == GradingPlan.Source.DETERMINISTIC) {
            var descriptor = CriterionDescriptorMessages
                    .findDeterministic(item.refId(), item.itemId(), item.label(), language)
                    .orElse(null);
            if (descriptor == null) {
                return item.withDescription(descriptionOrDefault(item, language));
            }
            return new GradingPlanViews.ItemResult(item.itemId(), item.refId(), item.source(), item.weight(),
                    item.effectiveWeight(), item.notApplicable(), item.priority(), item.minimum(),
                    item.score(), item.exactContribution(), item.contribution(),
                    descriptor.label(), descriptor.description(), item.feedback(), descriptor.scoringGuidance(), null,
                    item.aiPending(), item.nextAttemptAt());
        }
        if (item.source() == GradingPlan.Source.NON_DETERMINISTIC) {
            String guidance = item.scoringGuidance() != null
                    ? item.scoringGuidance() : guidanceByCriterion.get(item.itemId());
            String itemLanguage = guidance != null ? storedLanguage : null;
            return new GradingPlanViews.ItemResult(item.itemId(), item.refId(), item.source(), item.weight(),
                    item.effectiveWeight(), item.notApplicable(), item.priority(), item.minimum(),
                    item.score(), item.exactContribution(), item.contribution(),
                    item.label(), descriptionOrDefault(item, language), item.feedback(), guidance, itemLanguage,
                    item.aiPending(), item.nextAttemptAt());
        }
        return item;
    }

    /**
     * The description of a plan item, with a localized fallback for an item the catalog does not know or
     * an older rubric that stored none. An item never reaches the student with an empty description.
     * @param item the stored item
     * @param language the requested language
     * @return its own description, or the fallback of its source
     */
    private static String descriptionOrDefault(GradingPlanViews.ItemResult item, String language) {
        if (item.description() != null && !item.description().isBlank()) {
            return item.description();
        }
        String key = item.source() == GradingPlan.Source.NON_DETERMINISTIC
                ? "plan.item.non_deterministic.description" : "plan.item.deterministic.description";
        return CriterionDescriptorMessages.message(key, language);
    }
}
