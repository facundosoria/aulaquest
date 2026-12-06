package ar.edu.utn.frc.tup.p4.authoring.web;

import ar.edu.utn.frc.tup.p4.authoring.application.AuthoringDecisionCommand;
import ar.edu.utn.frc.tup.p4.authoring.application.AuthoringOperationService;
import ar.edu.utn.frc.tup.p4.authoring.application.AuthoringOperationView;
import ar.edu.utn.frc.tup.p4.authoring.application.AuthoringPendingProposalService;
import ar.edu.utn.frc.tup.p4.authoring.application.AuthoringProposalService;
import ar.edu.utn.frc.tup.p4.authoring.application.AuthoringProposalView;
import ar.edu.utn.frc.tup.p4.authoring.application.AuthoringSnapshotQueryService;
import ar.edu.utn.frc.tup.p4.authoring.application.AuthoringStartCommand;
import ar.edu.utn.frc.tup.p4.authoring.web.dto.AuthoringDecisionRequest;
import ar.edu.utn.frc.tup.p4.authoring.web.dto.AuthoringDraftFileRequest;
import ar.edu.utn.frc.tup.p4.authoring.web.dto.AuthoringOperationRequest;
import ar.edu.utn.frc.tup.p4.authoring.web.dto.AuthoringOperationResponse;
import ar.edu.utn.frc.tup.p4.authoring.web.dto.AuthoringProposalResponse;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.authoring.web.dto.AuthoringSnapshotResponse;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

/**
 * Professor-facing authoring copilot API. The front only talks to this service:
 * it polls the operation, reads the proposal and decides it. Accepting a
 * proposal never reaches Git; the existing template save remains the only Git
 * write.
 */
@RestController
@RequestMapping("${app.api.private-path}/challenges")
@RequiredArgsConstructor
@Tag(name = "Authoring copilot", description = "Durable LLM change set proposals for a practical challenge")
public class AuthoringCopilotController {

    /** Legacy role required by every authoring endpoint. */
    private static final String PROFESSOR_ROLE = "PROFESSOR";

    /** Permission required to read authoring operations and proposals. */
    private static final String AUTHORING_READ = "practical-challenge.authoring-copilot.read";

    /** Path variable of the challenge id. */
    private static final String CHALLENGE_ID = "challenge_id";

    /** Service of the durable operations. */
    private final AuthoringOperationService operations;

    /** Service of the reviewable proposals. */
    private final AuthoringProposalService proposals;

    /** Service that discovers the current pending proposal. */
    private final AuthoringPendingProposalService pendingProposals;

    /** Service that reads the frozen operation snapshot. */
    private final AuthoringSnapshotQueryService snapshots;

    /**
     * Starts an authoring operation or replays an identical request.
     * @param challengeId the challenge id
     * @param teacherId the professor id from the gateway
     * @param idempotencyKey the idempotency key of the request
     * @param request the instruction and the revision the front saw
     * @return 202 for a new operation, 200 for an identical replay
     */
    @RequirePerson
    @RequirePermission(value = "practical-challenge.authoring-copilot.write", legacyRoles = {PROFESSOR_ROLE})
    @PostMapping("/{challenge_id}/authoring/operations")
    @Operation(summary = "Start a durable authoring operation")
    public ResponseEntity<AuthoringOperationResponse> start(@PathVariable(CHALLENGE_ID) String challengeId,
            @RequestHeader(IdentityHeaders.USER_ID) String teacherId,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody AuthoringOperationRequest request) {
        List<AuthoringStartCommand.DraftFile> draftFiles = request.draftFiles() == null
                ? null : draftFiles(request.draftFiles());
        AuthoringOperationView view = operations.start(new AuthoringStartCommand(challengeId, teacherId,
                idempotencyKey, request.instruction(), request.baseRevision(), draftFiles));
        AuthoringOperationResponse body = AuthoringResponseMapper.toResponse(view);
        if (view.replay()) {
            return ResponseEntity.ok(body);
        }
        return ResponseEntity.accepted()
                .location(URI.create(ServletUriComponentsBuilder.fromCurrentRequest()
                        .path("/{operation_id}").buildAndExpand(body.operationId()).toUriString()))
                .body(body);
    }

    /**
     * Reads the state of an operation for polling.
     * @param challengeId the challenge id
     * @param operationId the operation id
     * @param teacherId the professor id from the gateway
     * @return the safe operation state
     */
    @RequirePerson
    @RequirePermission(value = AUTHORING_READ, legacyRoles = {PROFESSOR_ROLE})
    @GetMapping("/{challenge_id}/authoring/operations/{operation_id}")
    @Operation(summary = "Poll a durable authoring operation")
    public AuthoringOperationResponse operation(@PathVariable(CHALLENGE_ID) String challengeId,
            @PathVariable("operation_id") String operationId,
            @RequestHeader(IdentityHeaders.USER_ID) String teacherId) {
        return AuthoringResponseMapper.toResponse(operations.get(challengeId, operationId, teacherId));
    }

    /**
     * Reads the exact files sent to the LLM for an owned operation.
     * @param challengeId the challenge id
     * @param operationId the operation id
     * @param teacherId the professor id from the gateway
     * @return the frozen snapshot, never cached
     */
    @RequirePerson
    @RequirePermission(value = AUTHORING_READ, legacyRoles = {PROFESSOR_ROLE})
    @GetMapping("/{challenge_id}/authoring/operations/{operation_id}/snapshot")
    @Operation(summary = "Read the frozen snapshot of an authoring operation")
    public ResponseEntity<AuthoringSnapshotResponse> snapshot(@PathVariable(CHALLENGE_ID) String challengeId,
            @PathVariable("operation_id") String operationId,
            @RequestHeader(IdentityHeaders.USER_ID) String teacherId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(AuthoringResponseMapper.toResponse(
                        snapshots.get(challengeId, operationId, teacherId)));
    }

    /**
     * Reads a proposal for review.
     * @param challengeId the challenge id
     * @param proposalId the proposal id
     * @param teacherId the professor id from the gateway
     * @return the reviewable proposal
     */
    @RequirePerson
    @RequirePermission(value = AUTHORING_READ, legacyRoles = {PROFESSOR_ROLE})
    @GetMapping("/{challenge_id}/authoring/proposals/{proposal_id}")
    @Operation(summary = "Read a change set proposal")
    public AuthoringProposalResponse proposal(@PathVariable(CHALLENGE_ID) String challengeId,
            @PathVariable("proposal_id") String proposalId,
            @RequestHeader(IdentityHeaders.USER_ID) String teacherId) {
        return AuthoringResponseMapper.toResponse(proposals.get(challengeId, proposalId, teacherId));
    }

    /**
     * Finds the current pending proposal of the challenge without a local id.
     * A caller with no actionable pending proposal receives an empty answer.
     * @param challengeId the challenge id
     * @param teacherId the professor id from the gateway
     * @return 200 with the reviewable proposal, or 204 when there is none
     */
    @RequirePerson
    @RequirePermission(value = AUTHORING_READ, legacyRoles = {PROFESSOR_ROLE})
    @GetMapping("/{challenge_id}/authoring/proposals/pending")
    @Operation(summary = "Find the current pending change set proposal")
    public ResponseEntity<AuthoringProposalResponse> pending(@PathVariable(CHALLENGE_ID) String challengeId,
            @RequestHeader(IdentityHeaders.USER_ID) String teacherId) {
        return pendingProposals.findPending(challengeId, teacherId)
                .map(view -> ResponseEntity.ok(AuthoringResponseMapper.toResponse(view)))
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    /**
     * Records the professor decision. It never writes Git or the template.
     * @param challengeId the challenge id
     * @param proposalId the proposal id
     * @param teacherId the professor id from the gateway
     * @param request the decision and the selected paths
     * @return the decided proposal with the selected changes
     */
    @RequirePerson
    @RequirePermission(value = "practical-challenge.authoring-copilot.write", legacyRoles = {PROFESSOR_ROLE})
    @PostMapping("/{challenge_id}/authoring/proposals/{proposal_id}/decision")
    @Operation(summary = "Accept or reject a change set proposal")
    public AuthoringProposalResponse decide(@PathVariable(CHALLENGE_ID) String challengeId,
            @PathVariable("proposal_id") String proposalId,
            @RequestHeader(IdentityHeaders.USER_ID) String teacherId,
            @Valid @RequestBody AuthoringDecisionRequest request) {
        AuthoringProposalView view = proposals.decide(new AuthoringDecisionCommand(challengeId, proposalId,
                teacherId, request.decision(), request.acceptedPaths()));
        return AuthoringResponseMapper.toResponse(view);
    }

    private static List<AuthoringStartCommand.DraftFile> draftFiles(List<AuthoringDraftFileRequest> files) {
        List<AuthoringStartCommand.DraftFile> mapped = new ArrayList<>(files.size());
        for (AuthoringDraftFileRequest file : files) {
            mapped.add(file == null ? null
                    : new AuthoringStartCommand.DraftFile(file.path(), file.content()));
        }
        return mapped;
    }
}
