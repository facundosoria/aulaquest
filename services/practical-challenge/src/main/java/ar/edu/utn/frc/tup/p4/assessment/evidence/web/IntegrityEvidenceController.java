package ar.edu.utn.frc.tup.p4.assessment.evidence.web;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AiUsageProfileService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AiUsageService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.CodeProvenanceService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.CodeReplayService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.DefensePointsService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.EvidenceEventNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiTurnResponse;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageProfileResponse;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageResponse;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AttemptSimilarityResponse;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.CodeProvenanceResponse;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.CodeReplayResponse;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.DefensePointsResponse;
import ar.edu.utn.frc.tup.p4.assessment.similarity.application.SimilarityQueryService;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Teacher reads that help a professor decide what to open and what to ask: the submissions that look like this one,
 * where the code came from, how it changed and what to ask in an oral defense. Read only: none of them changes a
 * grade or says that anyone cheated (TML-020). Every read checks the teaching assignment of the attempt's course,
 * the organization of the attempt, and leaves a row in the access audit.
 */
@Tag(name = "Evidence review", description = "Teacher-facing read model of assessment evidence")
@RestController
@RequestMapping("${app.api.private-path}/assessment/attempts/{attemptId}")
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public class IntegrityEvidenceController {

    /** Catalog permission for teacher-facing assessment evidence, shared with the evidence read model. */
    private static final String ASSESSMENT_EVIDENCE_READ_PERMISSION = "practical-challenge.assessment-evidence.read";

    /** Legacy role accepted while authorization is off or in shadow mode. */
    private static final String PROFESSOR_ROLE = "PROFESSOR";

    /** Successful read status in OpenAPI. */
    private static final String STATUS_OK = "200";

    /** Cache policy of every private read. */
    private static final String NO_STORE = "private, no-store";

    /** Checks and audit shared with the evidence read model. */
    private final IntegrityReadSupport support;

    /** Stored similarity. */
    private final SimilarityQueryService similarityQueries;

    /** Origin estimate. */
    private final CodeProvenanceService provenanceEstimates;

    /** Replay of the code. */
    private final CodeReplayService replays;

    /** Oral defense points. */
    private final DefensePointsService defenseSelection;

    /** Reads of the AI use of an attempt. */
    private final AiUsageService aiUsageReads;

    /** Profile of the AI use of an attempt. */
    private final AiUsageProfileService aiUsageProfiles;

    /**
     * Reads the submissions of the same course that look like an attempt.
     * @param attemptId the attempt
     * @param callerId the gateway validated caller
     * @param authentication the caller authorities
     * @param request the request, for the audit
     * @return the stored pairs with their shared fragments
     */
    @Operation(summary = "Read the similar submissions of an attempt",
            description = "Pairs stored by the comparison job after the attempt froze, limited to the course of the "
                    + "attempt, with the matched fragments. A comparison to read, not an alert: small challenges "
                    + "converge to similar solutions. Status says whether the job finished.")
    @ApiResponses({
            @ApiResponse(responseCode = STATUS_OK, description = "Stored pairs",
                    content = @Content(schema = @Schema(implementation = AttemptSimilarityResponse.class))),
            @ApiResponse(responseCode = "403", description = "Not a teacher of the course",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "404", description = "Attempt not found in the caller organization")
    })
    @RequirePerson
    @RequirePermission(value = ASSESSMENT_EVIDENCE_READ_PERMISSION, legacyRoles = {PROFESSOR_ROLE})
    @GetMapping("/similarity")
    public ResponseEntity<AttemptSimilarityResponse> similarity(@PathVariable String attemptId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Parameter(hidden = true) Authentication authentication,
            @Parameter(hidden = true) HttpServletRequest request) {
        support.authorize(attemptId, callerId, authentication, request, "SIMILARITY");
        AttemptSimilarityResponse body = similarityQueries.read(attemptId);
        support.granted(attemptId, callerId, authentication, request, "SIMILARITY", body.pairs().size());
        return ResponseEntity.ok().header("Cache-Control", NO_STORE).body(body);
    }

    /**
     * Estimates where the code of an attempt came from.
     * @param attemptId the attempt
     * @param callerId the gateway validated caller
     * @param authentication the caller authorities
     * @param request the request, for the audit
     * @return the typed, pasted, tutor-similar and unexplained characters, marked as an estimate
     */
    @Operation(summary = "Estimate the origin of the code of an attempt",
            description = "Characters that appeared as typing, next to an outside paste, next to a paste that "
                    + "resembles a tutor response, or in a large block no paste explains. Always an estimate by "
                    + "timing (estimated is true); it says how the text appeared, not who wrote it.")
    @ApiResponses({
            @ApiResponse(responseCode = STATUS_OK, description = "Estimate",
                    content = @Content(schema = @Schema(implementation = CodeProvenanceResponse.class))),
            @ApiResponse(responseCode = "403", description = "Not a teacher of the course",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "404", description = "Attempt not found in the caller organization")
    })
    @RequirePerson
    @RequirePermission(value = ASSESSMENT_EVIDENCE_READ_PERMISSION, legacyRoles = {PROFESSOR_ROLE})
    @GetMapping("/evidence/provenance")
    public ResponseEntity<CodeProvenanceResponse> provenance(@PathVariable String attemptId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Parameter(hidden = true) Authentication authentication,
            @Parameter(hidden = true) HttpServletRequest request) {
        support.authorize(attemptId, callerId, authentication, request, "PROVENANCE");
        CodeProvenanceResponse body = provenanceEstimates.estimate(attemptId);
        support.granted(attemptId, callerId, authentication, request, "PROVENANCE", 1);
        return ResponseEntity.ok().header("Cache-Control", NO_STORE).body(body);
    }

    /**
     * Reads one page of the changes of the code of an attempt.
     * @param attemptId the attempt
     * @param cursor the offset the page starts at
     * @param limit steps per page
     * @param callerId the gateway validated caller
     * @param authentication the caller authorities
     * @param request the request, for the audit
     * @return the changes grouped by file, each with the state of the file after it
     */
    @Operation(summary = "Replay the changes of the code of an attempt",
            description = "The recorded changes file by file, in order, each with the state of the file after it. "
                    + "The agent records diffs of at most 64 KiB: a step cut at that limit has partial true and its "
                    + "content is incomplete. Paged by offset.")
    @ApiResponses({
            @ApiResponse(responseCode = STATUS_OK, description = "One page of steps",
                    content = @Content(schema = @Schema(implementation = CodeReplayResponse.class))),
            @ApiResponse(responseCode = "400", description = "Invalid cursor or limit"),
            @ApiResponse(responseCode = "403", description = "Not a teacher of the course",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "404", description = "Attempt not found in the caller organization")
    })
    @RequirePerson
    @RequirePermission(value = ASSESSMENT_EVIDENCE_READ_PERMISSION, legacyRoles = {PROFESSOR_ROLE})
    @GetMapping("/evidence/replay")
    public ResponseEntity<CodeReplayResponse> replay(@PathVariable String attemptId,
            @RequestParam(name = "cursor", required = false) String cursor,
            @RequestParam(name = "limit", required = false) Integer limit,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Parameter(hidden = true) Authentication authentication,
            @Parameter(hidden = true) HttpServletRequest request) {
        support.authorize(attemptId, callerId, authentication, request, "REPLAY");
        CodeReplayResponse body = replays.read(attemptId, cursor, limit);
        support.granted(attemptId, callerId, authentication, request, "REPLAY",
                body.files().stream().mapToInt(file -> file.steps().size()).sum());
        return ResponseEntity.ok().header("Cache-Control", NO_STORE).body(body);
    }

    /**
     * Picks the stretches of code to ask about in an oral defense.
     * @param attemptId the attempt
     * @param callerId the gateway validated caller
     * @param authentication the caller authorities
     * @param request the request, for the audit
     * @return up to four points with their reason and the events behind them
     */
    @Operation(summary = "Suggest the stretches of code to ask about",
            description = "Up to four stretches the signals point at, each with the reason, the first lines of the "
                    + "text when it was recorded and the events behind it. A reason to ask, never a charge.")
    @ApiResponses({
            @ApiResponse(responseCode = STATUS_OK, description = "Up to four points",
                    content = @Content(schema = @Schema(implementation = DefensePointsResponse.class))),
            @ApiResponse(responseCode = "403", description = "Not a teacher of the course",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "404", description = "Attempt not found in the caller organization")
    })
    @RequirePerson
    @RequirePermission(value = ASSESSMENT_EVIDENCE_READ_PERMISSION, legacyRoles = {PROFESSOR_ROLE})
    @GetMapping("/evidence/defense-points")
    public ResponseEntity<DefensePointsResponse> defensePoints(@PathVariable String attemptId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Parameter(hidden = true) Authentication authentication,
            @Parameter(hidden = true) HttpServletRequest request) {
        support.authorize(attemptId, callerId, authentication, request, "DEFENSE_POINTS");
        DefensePointsResponse body = defenseSelection.points(attemptId);
        support.granted(attemptId, callerId, authentication, request, "DEFENSE_POINTS", body.points().size());
        return ResponseEntity.ok().header("Cache-Control", NO_STORE).body(body);
    }

    /**
     * Summarizes how the student used AI in an attempt.
     * @param attemptId the attempt
     * @param callerId the gateway validated caller
     * @param authentication the caller authorities
     * @param request the request, for the audit
     * @return messages by profile, cost, indicators of the conversation, the origin of the code and the agent turns
     */
    @Operation(summary = "Read the AI usage of an attempt",
            description = "Messages by profile, steps, tokens, the share of questions that ask for the solution, what "
                    + "followed each question, repeated questions, policy denials, the origin of the lines of code "
                    + "and the agent turns. It describes what happened; it says nothing about intention.")
    @ApiResponses({
            @ApiResponse(responseCode = STATUS_OK, description = "Usage",
                    content = @Content(schema = @Schema(implementation = AiUsageResponse.class))),
            @ApiResponse(responseCode = "403", description = "Not a teacher of the course",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "404", description = "Attempt not found in the caller organization")
    })
    @RequirePerson
    @RequirePermission(value = ASSESSMENT_EVIDENCE_READ_PERMISSION, legacyRoles = {PROFESSOR_ROLE})
    @GetMapping("/evidence/ai-usage")
    public ResponseEntity<AiUsageResponse> aiUsage(@PathVariable String attemptId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Parameter(hidden = true) Authentication authentication,
            @Parameter(hidden = true) HttpServletRequest request) {
        support.authorize(attemptId, callerId, authentication, request, "AI_USAGE");
        AiUsageResponse body = aiUsageReads.usage(attemptId);
        support.granted(attemptId, callerId, authentication, request, "AI_USAGE", 1);
        return ResponseEntity.ok().header("Cache-Control", NO_STORE).body(body);
    }

    /**
     * Reads the AI usage profile of an attempt: indicators, patterns and feedback.
     * @param attemptId the attempt
     * @param callerId the gateway validated caller
     * @param authentication the caller authorities
     * @param request the request, for the audit
     * @return the profile stored when the attempt closed, or one computed now when none was stored
     */
    @Operation(summary = "Read the AI usage profile of an attempt",
            description = "Indicators, recognized patterns and feedback codes of the AI use, computed without an LLM "
                    + "from the evidence. Stored when the attempt closes; an open attempt, or one that closed before "
                    + "the profile existed, is computed on the spot and not stored. Formative: it never changes the "
                    + "grade. available=false with a NO_AI_USED note when the attempt used no AI.")
    @ApiResponses({
            @ApiResponse(responseCode = STATUS_OK, description = "Profile",
                    content = @Content(schema = @Schema(implementation = AiUsageProfileResponse.class))),
            @ApiResponse(responseCode = "403", description = "Not a teacher of the course",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "404", description = "Attempt not found in the caller organization")
    })
    @RequirePerson
    @RequirePermission(value = ASSESSMENT_EVIDENCE_READ_PERMISSION, legacyRoles = {PROFESSOR_ROLE})
    @GetMapping("/evidence/ai-usage/profile")
    public ResponseEntity<AiUsageProfileResponse> aiUsageProfile(@PathVariable String attemptId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Parameter(hidden = true) Authentication authentication,
            @Parameter(hidden = true) HttpServletRequest request) {
        support.authorize(attemptId, callerId, authentication, request, "AI_USAGE");
        AiUsageProfileResponse body = aiUsageProfiles.profile(attemptId);
        support.granted(attemptId, callerId, authentication, request, "AI_USAGE", 1);
        return ResponseEntity.ok().header("Cache-Control", NO_STORE).body(body);
    }

    /**
     * Rebuilds one agent turn.
     * @param attemptId the attempt
     * @param turnId the turn
     * @param callerId the gateway validated caller
     * @param authentication the caller authorities
     * @param request the request, for the audit
     * @return the steps of the turn, the tools each asked for and what became of every edit
     */
    @Operation(summary = "Rebuild an agent turn",
            description = "The steps of one agent turn, the tools each step asked for and the classification of every "
                    + "edit (applied, applied then edited, discarded, human or unknown).")
    @ApiResponses({
            @ApiResponse(responseCode = STATUS_OK, description = "The turn",
                    content = @Content(schema = @Schema(implementation = AiTurnResponse.class))),
            @ApiResponse(responseCode = "403", description = "Not a teacher of the course",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "404", description = "Attempt or turn not found")
    })
    @RequirePerson
    @RequirePermission(value = ASSESSMENT_EVIDENCE_READ_PERMISSION, legacyRoles = {PROFESSOR_ROLE})
    @GetMapping("/evidence/ai-turns/{turnId}")
    public ResponseEntity<AiTurnResponse> aiTurn(@PathVariable String attemptId, @PathVariable String turnId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Parameter(hidden = true) Authentication authentication,
            @Parameter(hidden = true) HttpServletRequest request) {
        support.authorize(attemptId, callerId, authentication, request, "AI_TURN");
        AiTurnResponse body = aiUsageReads.turn(attemptId, turnId)
                .orElseThrow(() -> new EvidenceEventNotFoundException(turnId));
        support.granted(attemptId, callerId, authentication, request, "AI_TURN", body.steps().size());
        return ResponseEntity.ok().header("Cache-Control", NO_STORE).body(body);
    }
}
