package ar.edu.utn.frc.tup.p4.challenges.controller;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeCopyService;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.platform.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.CopyOperationResponse;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.CopyToCohortRequest;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CopyOperationStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Copy of a published challenge into another course cohort (F-07). */
@RestController
@RequestMapping("${app.api.private-path}/challenges")
@SuppressWarnings("PMD.CommentSize")
public class ChallengeCopyController {
    /** Permission to copy a challenge into a cohort. */
    private static final String CHALLENGE_COPY = "engine-challenge.challenge.copy";
    /** Legacy role of professors. */
    private static final String PROFESSOR = "PROFESSOR";
    /** Legacy role of administrators. */
    private static final String ADMIN = "ADMIN";
    /** Legacy role of titular gestores. */
    private static final String GESTOR = "GESTOR";

    /** Copy use case. */
    private final ChallengeCopyService copies;
    /** Engine path prefix used to build Location headers. */
    private final String basePath;

    /** Creates the copy adapter.
     * @param copyService copy use case
     * @param enginePath configured engine path prefix
     */
    public ChallengeCopyController(ChallengeCopyService copyService,
            @Value("${app.api.private-path}") String enginePath) {
        copies = copyService;
        basePath = enginePath;
    }

    /**
     * Copies a published challenge into a course cohort the caller teaches.
     * Fresh completions answer 201 with the destination challenge; pending operations
     * answer 202 with the operation query; replays and FAILED states answer 200. A
     * definitive failure on this call answers its problem+json error; repeating the
     * same key then returns the FAILED body.
     * @param challengeId origin challenge
     * @param idempotencyKey client-generated request key
     * @param request destination course cohort
     * @param authentication authenticated caller
     * @return operation state with the matching status code
     */
    @PostMapping("/{challengeId}/copy-to-cohort")
    @RequirePermission(value = CHALLENGE_COPY, legacyRoles = {PROFESSOR, ADMIN, GESTOR})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(operationId = "copyChallengeToCohort", summary = "Copy a published challenge into a course cohort",
            description = "Requires Idempotency-Key (8-128 visible ASCII characters). The copy keeps the current "
                    + "academic version, is published with confirmed theoretical and practical content, and never "
                    + "carries attempts, progress, overrides or prerequisites. A completed copy of the same origin "
                    + "into the same destination cohort is reused and answers 200.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "201", description = "Challenge copied and published"),
            @ApiResponse(responseCode = "202", description = "Remote content copy still pending"),
            @ApiResponse(responseCode = "200", description = "Replayed or failed operation"),
            @ApiResponse(responseCode = "400", description = "Missing or invalid Idempotency-Key or body"),
            @ApiResponse(responseCode = "403", description = "Caller may not copy the origin or teach the destination"),
            @ApiResponse(responseCode = "404", description = "Origin challenge not found"),
            @ApiResponse(responseCode = "409", description = "Idempotency key reused with another copy, or origin not published"),
            @ApiResponse(responseCode = "502", description = "A content provider rejected the copy"),
            @ApiResponse(responseCode = "503", description = "A content provider is unavailable")
    })
    public ResponseEntity<CopyOperationResponse> copy(
            @PathVariable("challengeId") UUID challengeId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CopyToCohortRequest request,
            Authentication authentication) {
        ChallengeCopyService.CopyRequestResult result = copies.requestCopy(
                CurrentUser.from(authentication), challengeId, request.destinationCourseCohortId(), idempotencyKey);
        ChallengeCopyService.CopyOperationView operation = result.operation();
        CopyOperationResponse body = body(operation);
        URI operationUri = URI.create(basePath + "/challenges/copy-operations/" + operation.operationId());
        if (operation.status() == CopyOperationStatus.COMPLETED && !result.replayed()) {
            return ResponseEntity.created(operationUri)
                    .body(body);
        }
        HttpStatus status = operation.status() == CopyOperationStatus.PENDING
                ? HttpStatus.ACCEPTED
                : HttpStatus.OK;
        return ResponseEntity.status(status).header(HttpHeaders.LOCATION, operationUri.toString()).body(body);
    }

    /**
     * Reads one operation of the requesting person.
     * @param operationId operation identity
     * @param authentication authenticated caller
     * @return current operation state, or 404 for foreign or unknown operations
     */
    @GetMapping("/copy-operations/{operationId}")
    @RequirePermission(value = CHALLENGE_COPY, legacyRoles = {PROFESSOR, ADMIN, GESTOR})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(operationId = "getCopyOperation", summary = "Query a copy-to-cohort operation")
    public ResponseEntity<CopyOperationResponse> operation(
            @PathVariable("operationId") UUID operationId,
            Authentication authentication) {
        CurrentUser caller = CurrentUser.from(authentication);
        ChallengeCopyService.CopyOperationView view =
                copies.operation(caller.id(), caller.organizationId(), operationId);
        URI operationUri = URI.create(basePath + "/challenges/copy-operations/" + operationId);
        return ResponseEntity.ok().header(HttpHeaders.LOCATION, operationUri.toString()).body(body(view));
    }

    private static CopyOperationResponse body(ChallengeCopyService.CopyOperationView view) {
        return new CopyOperationResponse(view.operationId(), view.destinationId(), view.destinationId(),
                view.status().name(), view.sourceChallengeId(), view.sourceVersion(), view.error(), view.error(),
                view.destinationCourseCohortId());
    }
}
