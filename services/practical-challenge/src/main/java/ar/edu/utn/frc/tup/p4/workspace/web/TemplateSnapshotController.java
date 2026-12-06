package ar.edu.utn.frc.tup.p4.workspace.web;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.exceptions.FrontendKindException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateSnapshotService;
import ar.edu.utn.frc.tup.p4.workspace.domain.TemplateSnapshot;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.TemplateSnapshotNotFoundException;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.TemplateSnapshotResponse;

import lombok.RequiredArgsConstructor;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import jakarta.servlet.http.HttpServletRequest;

import java.util.Locale;
import java.util.UUID;

/**
 * Serves the read-only snapshot of the base template of a challenge type, so the
 * professor editor can open before the challenge repository finishes generating.
 */
@RestController
@SuppressWarnings({"PMD.CommentSize", "PMD.UnusedFormalParameter"})
@RequestMapping("${app.api.private-path}/challenge-types")
@RequiredArgsConstructor
public class TemplateSnapshotController {

    /** Gateway principal type of an authenticated person. */
    private static final String USER_PRINCIPAL = "user";

    /**
     * Template snapshot use cases.
     */
    private final TemplateSnapshotService service;

    /** Validated person organization context of the preview entry. */
    private final OrganizationAccess organizationAccess;

    /** Configured identity header names. */
    private final AuthzProperties authzProperties;

    /**
     * Reads the template snapshot of a challenge type.
     * @param type the challenge type name, for example {@code ALGORITHMS_WITH_AUTOMATIC_TESTS}
     * @param frontendKind optional frontend selected for a Java challenge
     * @param courseCohortId retained for API compatibility; it is not a tenant authority
     * @param organizationId institutional organization, required and trusted only for a service principal
     * @return the snapshot id, base repository, tree sha and files
     */
    @Operation(summary = "Read the template snapshot of a challenge type",
            description = "Returns the files a freshly generated challenge repository would serve from "
                    + "template/files?ref=main (public files of main merged with the hidden files of the tests "
                    + "branch), read from the base template. The snapshot is cached by base commit and is "
                    + "immutable; snapshot_id is that commit. frontend_kind selects a Java composite template "
                    + "and defaults to none. course_cohort_id is transitional and optional. A person resolves the "
                    + "tenant from the gateway identity; a service principal must send organization_id. "
                    + "404 when the type is unknown, the tenant is missing or invalid, or the type has no base "
                    + "template.")
    @RequirePermission(value = "practical-challenge.challenge-authoring.read", legacyRoles = {"PROFESSOR", "GESTOR", "ADMIN"},
            serviceScopes = {"practical-challenge.challenge-authoring.read"})
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Template snapshot",
                    content = @Content(schema = @Schema(implementation = TemplateSnapshotResponse.class))),
            @ApiResponse(responseCode = "400", description = "Unknown or unavailable frontend_kind",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize("hasAuthority('ROLE_PERSON') or (hasRole('MS') and hasAuthority('practical-challenge.challenge-authoring.read'))")
    @GetMapping("/{type}/template-snapshot")
    public TemplateSnapshotResponse templateSnapshot(@PathVariable String type,
            @Parameter(description = "Selected Java frontend: angular, typescript, javascript or static")
            @RequestParam(name = "frontend_kind", required = false) String frontendKind,
            @Parameter(description = "Retained for API compatibility; it is not a tenant authority")
            @RequestParam(name = "course_cohort_id", required = false) String courseCohortId,
            @Parameter(description = "Institutional organization; required and trusted only for a service principal")
            @RequestParam(name = "organization_id", required = false) String organizationId) {
        ChallengeType challengeType = parse(type);
        FrontendKind selected = parseFrontendKind(frontendKind);
        TemplateSnapshot snapshot = service.snapshotForType(challengeType, selected, previewOrganization(organizationId));
        return new TemplateSnapshotResponse(snapshot.snapshotId(), snapshot.baseRepository(), snapshot.treeSha(),
                WorkspaceFileMapper.toResponse(snapshot.files()));
    }

    /**
     * Resolves the preview tenant. A person always uses the gateway organization,
     * never the query parameter; a service principal must send an explicit
     * {@code organization_id} and is rejected with the generic 404 without it.
     * @param requestedOrganizationId organization_id query parameter, if any
     * @return the validated preview organization
     */
    private UUID previewOrganization(String requestedOrganizationId) {
        HttpServletRequest request = currentRequest();
        String principalType = request == null
                ? null : request.getHeader(authzProperties.getHeaders().getPrincipalType());
        if (USER_PRINCIPAL.equals(principalType)) {
            return organizationAccess.currentPersonOrganization();
        }
        UUID organizationId = uuid(requestedOrganizationId);
        if (organizationId == null) {
            throw new ResourceNotFoundException();
        }
        return organizationId;
    }

    private static HttpServletRequest currentRequest() {
        var attributes = RequestContextHolder.getRequestAttributes();
        return attributes instanceof ServletRequestAttributes servlet ? servlet.getRequest() : null;
    }

    private static UUID uuid(String value) {
        if (value == null || !value.matches("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")) {
            return null;
        }
        return UUID.fromString(value);
    }

    private static ChallengeType parse(String type) {
        try {
            return ChallengeType.valueOf(type.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            throw new TemplateSnapshotNotFoundException("The challenge type " + type + " does not exist", unknown);
        }
    }

    private static FrontendKind parseFrontendKind(String frontendKind) {
        if (frontendKind == null) {
            return FrontendKind.NONE;
        }
        try {
            return FrontendKind.valueOf(frontendKind.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            FrontendKindException failure = new FrontendKindException(PracticalErrorCode.FRONTEND_KIND_UNKNOWN,
                    "Unknown frontend_kind: " + frontendKind);
            failure.initCause(unknown);
            throw failure;
        }
    }
}
