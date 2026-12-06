package ar.edu.utn.frc.tup.p4.challenges.controller;

import ar.edu.utn.frc.tup.p4.attempts.controller.AttemptQueryController;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeReads;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.PracticalAuthoringContextResponse;
import io.swagger.v3.oas.annotations.Operation;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Motor-owned theoretical metadata for authenticated service authoring. */
@RestController
@SuppressWarnings("PMD.CommentSize")
@RequiredArgsConstructor
@RequestMapping("${app.api.private-path}/challenges")
public class TheoreticalAuthoringController {
    /** Read-only metadata queries. */
    private final ChallengeReads reads;

    /** Returns the organization, author and course cohort Motor stored for a theoretical challenge, so
     * Tema 04 never takes them from the professor's request on a first composition. Same access rules
     * as the practical context: only the theoretical service, only the Gateway organization.
     * @param id Motor identity
     * @param requestedOrganizationId optional query value, documented for callers but not compared: the Gateway
     *        organization alone decides, as in the practical context
     * @param authentication Gateway-provided identity
     * @return current metadata
     */
    @GetMapping("/{id}/theoretical-authoring-context")
    @RequirePermission(value = "engine-challenge.challenge.read",
            serviceScopes = {"challenges.catalog.read"})
    @PreAuthorize("hasRole('MS') and (authentication.name == '" + AttemptQueryController.THEORETICAL_SERVICE_ID
            + "' or authentication.name == '" + AttemptQueryController.ALT_THEORETICAL_SERVICE_ID + "')")
    @Operation(operationId = "getTheoreticalAuthoringContext", summary = "Get theoretical challenge authoring context",
            tags = {"theoretical-authoring-context-controller"})
    public PracticalAuthoringContextResponse get(@PathVariable UUID id,
            @RequestParam(name = "organization_id", required = false) UUID requestedOrganizationId,
            Authentication authentication) {
        UUID organizationId = CurrentUser.organizationOf(authentication);
        return reads.theoreticalAuthoring(id, organizationId);
    }
}
