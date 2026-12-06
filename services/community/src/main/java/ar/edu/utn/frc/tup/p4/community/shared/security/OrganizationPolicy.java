package ar.edu.utn.frc.tup.p4.community.shared.security;

import ar.edu.utn.frc.tup.p4.authz.AuthzIdentity;
import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.authz.ResourceOrgGuard;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/** Resolves explicit organization context and applies row ownership guards. */
@Component
public final class OrganizationPolicy {

    /** Logger for shadow organization guard mismatches. */
    private static final Logger LOG = LoggerFactory.getLogger(OrganizationPolicy.class);

    /** Generic detail shared by missing and cross-organization resource responses. */
    private static final String NOT_FOUND_DETAIL = "Resource not found";

    /** Whether persisted row ownership mismatches are rejected. */
    private final boolean enforceRowOrganizationGuard;

    /** Whether persisted row ownership mismatches are logged. */
    private final boolean logRowOrganizationGuard;

    /**
     * Starter guard used to return the shared generic not-found
     * response for persisted rows.
     */
    private final ResourceOrgGuard resourceOrgGuard;

    /**
     * Creates the policy with the configured persisted-row guard mode.
     * @param mode configured mode: {@code off}, {@code shadow} or {@code on}
     * @param pResourceOrgGuard starter guard for persisted resource ownership
     */
    @Autowired
    public OrganizationPolicy(@Value("${app.multi-org.mode:on}") final String mode,
            final ResourceOrgGuard pResourceOrgGuard) {
        final String normalized = mode.toLowerCase(Locale.ROOT);
        if (!"off".equals(normalized) && !"shadow".equals(normalized) && !"on".equals(normalized)) {
            throw new IllegalArgumentException("app.multi-org.mode must be off, shadow or on");
        }
        this.enforceRowOrganizationGuard = "on".equals(normalized);
        this.logRowOrganizationGuard = "shadow".equals(normalized);
        this.resourceOrgGuard = pResourceOrgGuard;
    }

    /** Creates a strict policy for callers without a Spring context. */
    public OrganizationPolicy() {
        this("on", null);
    }

    /**
     * Resolves organization for a person principal.
     * @param principal authenticated principal
     * @return the selected organization
     */
    public UUID forPerson(final GatewayPrincipal principal) {
        final UUID organizationId = principal == null || !principal.isPerson()
                ? null : principal.organizationId();
        return require(organizationId);
    }

    /**
     * Resolves organization from the authenticated request principal.
     * @return the selected organization
     */
    public UUID forCurrentRequest() {
        final Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        final Object principal = authentication == null ? null : authentication.getPrincipal();
        return forPerson(principal instanceof GatewayPrincipal gatewayPrincipal ? gatewayPrincipal : null);
    }

    /**
     * Requires an organization from a trusted source.
     * @param organizationId organization received from the trusted source
     * @return the explicit organization
     */
    public UUID require(final UUID organizationId) {
        if (organizationId == null) {
            throw CommunityException.notFound(NOT_FOUND_DETAIL);
        }
        return organizationId;
    }

    /**
     * Verifies an externally returned owner against the requested organization.
     * @param expectedOrganizationId organization supplied by the trusted caller
     * @param actualOrganizationId organization returned for the persisted resource
     */
    public void requireMatches(final UUID expectedOrganizationId, final UUID actualOrganizationId) {
        if (!require(expectedOrganizationId).equals(require(actualOrganizationId))) {
            throw CommunityException.notFound(NOT_FOUND_DETAIL);
        }
    }

    /**
     * Applies the starter's configured organization guard to a persisted row.
     * @param user gateway identity for the current person
     * @param resourceOrganizationId organization read from the persisted row
     */
    @SuppressWarnings("PMD.PreserveStackTrace")
    public void requirePersonOwns(final UserIdentity user, final UUID resourceOrganizationId) {
        if (user == null || user.userId() == null) {
            throw CommunityException.notFound(NOT_FOUND_DETAIL);
        }
        final UUID callerOrganizationId = require(user.organizationId());
        final UUID ownerOrganizationId = require(resourceOrganizationId);
        if (callerOrganizationId.equals(ownerOrganizationId)) {
            return;
        }
        if (logRowOrganizationGuard) {
            LOG.warn("Organization row guard mismatch for user_id={} caller_organization_id={} "
                    + "resource_organization_id={}", user.userId(), callerOrganizationId, ownerOrganizationId);
        }
        if (!enforceRowOrganizationGuard) {
            return;
        }
        if (resourceOrgGuard == null) {
            throw CommunityException.notFound(NOT_FOUND_DETAIL);
        }
        final AuthzIdentity identity = new AuthzIdentity(user.userId(), callerOrganizationId,
                user.roles() == null ? Set.of() : user.roles(), false, true, null, null, null);
        try {
            resourceOrgGuard.require(identity, ownerOrganizationId);
        } catch (final ResourceNotFoundException ex) {
            // The starter's 404 has another body; this one
            // must look like the 404 of a missing id. Not
            // chained: Spring also matches handlers by cause.
            throw CommunityException.notFound(NOT_FOUND_DETAIL);
        }
    }
}
