package ar.edu.utn.frc.tup.p4.challenges.controller;

import ar.edu.utn.frc.tup.p4.attempts.controller.AiEvaluationController;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.PracticalAuthoringContextResponse;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeReads;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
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

/** Motor-owned practical metadata for authenticated service authoring. */
@RestController
@SuppressWarnings("PMD.CommentSize")
@RequiredArgsConstructor
@RequestMapping("${app.api.private-path}/challenges")
public class PracticalAuthoringController {
    /** Read-only metadata queries. */
    private final ChallengeReads reads;

    /** Returns metadata without taking over content authoring.
     * A dedicated read scope is pending with Identity (see docs/identity-adoption-plan.md, item 8), so
     * today the route checks the caller client and the organization: only practical-challenge-service
     * may read, and only challenges of the organization named in organization_id.
     * @param id Motor identity
     * @param requestedOrganizationId optional query value compared with the Gateway organization
     * @param authentication Gateway-provided identity
     * @return current metadata
     */
    @GetMapping("/{id}/practical-authoring-context")
    @RequirePermission(value = "engine-challenge.challenge.read",
            serviceScopes = {"challenges.catalog.read"})
    @PreAuthorize("hasRole('MS') and authentication.name == '" + AiEvaluationController.PRACTICAL_SERVICE + "'")
    @Operation(operationId = "get", summary = "Get practical challenge authoring context",
            tags = {"practical-authoring-context-controller"})
    public PracticalAuthoringContextResponse get(@PathVariable UUID id,
            @RequestParam(name = "organization_id", required = false) UUID requestedOrganizationId,
            Authentication authentication) {
        UUID organizationId = CurrentUser.organizationOf(authentication);
        return reads.practicalAuthoring(id, organizationId);
    }
}
