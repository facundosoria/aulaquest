package ar.edu.utn.frc.tup.p4.community.forums.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.community.forums.dtos.TagResponse;
import ar.edu.utn.frc.tup.p4.community.forums.services.TagService;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Cohort-scoped tag autocomplete for authenticated users. */
@RestController
@RequestMapping("${app.api.private-path:/api/community}/cohorts/{cohortId}/tags")
public class TagController {

    /** Authorized tag operations. */
    private final TagService service;

    /**
     * Creates the controller.
     * @param tagService tag operations
     */
    public TagController(final TagService tagService) {
        this.service = tagService;
    }

    /**
     * Lists popular tags matching a normalized prefix.
     * @param cohortId owning cohort
     * @param query optional prefix
     * @param principal gateway identity
     * @return at most twenty suggestions by usage; only tags in use when no prefix
     */
    @GetMapping
    @RequirePermission(value = "community.cohort.read")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Suggest cohort tags by normalized prefix, ordered by usage; without a prefix, only tags in use")
    public List<TagResponse> suggest(@PathVariable final UUID cohortId,
            @RequestParam(name = "q", required = false) final String query,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return service.suggest(cohortId, query, principal);
    }
}
