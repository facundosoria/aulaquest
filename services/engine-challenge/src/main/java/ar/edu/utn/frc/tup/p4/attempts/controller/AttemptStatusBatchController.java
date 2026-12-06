package ar.edu.utn.frc.tup.p4.attempts.controller;

import ar.edu.utn.frc.tup.p4.attempts.service.AttemptStatusBatchService;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptStatusBatchRequest;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptStatusBatchResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Service-only batch lookup of attempt status. */
@RestController
@RequestMapping("${app.api.private-path}/attempts/status")
public class AttemptStatusBatchController {
    /** Batch status query. */
    private final AttemptStatusBatchService statuses;

    /** Creates the HTTP adapter.
     * @param service batch status query
     */
    public AttemptStatusBatchController(AttemptStatusBatchService service) {
        statuses = service;
    }

    /** Looks up statuses without modifying attempts.
     * @param request attempt identifiers
     * @param authentication Gateway identity holding the owning organization
     * @return one result per requested identifier
     */
    @PostMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    @RequirePermission(value = "engine-challenge.attempt.read",
            serviceScopes = {"engine-challenge.attempt.status.read"})
    @PreAuthorize("T(ar.edu.utn.frc.tup.p4.platform.security.GatewayPrincipal).service(authentication) "
            + "and hasAuthority('engine-challenge.attempt.status.read')")
    @Operation(operationId = "getAttemptStatuses", summary = "Look up attempt statuses",
            description = "Service-only batch lookup, limited to 100 identifiers. COMPLETED and FAILED "
                    + "are closed. closure_event_published is true after a recorded broker acknowledgement, "
                    + "false when a retained event has no recorded acknowledgement, and null when no evidence "
                    + "is retained. False does not rule out delivery; true does not guarantee consumption "
                    + "or settlement.",
            tags = {"attempt-controller"})
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Attempt statuses returned"),
            @ApiResponse(responseCode = "400", description = "Invalid batch", content = @Content),
            @ApiResponse(responseCode = "401", description = "Missing or invalid identity", content = @Content),
            @ApiResponse(responseCode = "403", description = "Service scope required", content = @Content)
    })
    public AttemptStatusBatchResponse lookup(
            @Valid @RequestBody AttemptStatusBatchRequest request, Authentication authentication) {
        return statuses.lookup(request.attemptIds(), CurrentUser.organizationOf(authentication));
    }
}
