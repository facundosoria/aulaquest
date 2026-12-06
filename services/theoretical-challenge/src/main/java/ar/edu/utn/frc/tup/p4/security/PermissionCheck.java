package ar.edu.utn.frc.tup.p4.security;

import ar.edu.utn.frc.tup.p4.authz.AuthzIdentity;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.PermissionDeniedException;
import ar.edu.utn.frc.tup.p4.authz.PermissionEvaluator;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * HU112 - Asks the starter whether the current person holds a permission, without failing.
 *
 * <p>For endpoints that one of two permissions opens and that change what they show with it: the correction
 * history and rectifications are open to the professor of the content ({@code correction.read}) and to an ADMIN
 * auditing the organization ({@code correction.audit}). {@code @RequirePermission} takes one code (open question
 * F1 to Identity), so the any-of lives here. It follows the configured mode: {@code off} and {@code shadow} decide
 * by the legacy role, {@code on} by the permission, and every evaluation is logged as {@code authz.decision}.</p>
 */
@Component
@RequiredArgsConstructor
public class PermissionCheck {

    /** The starter's evaluator, the same one {@code @RequirePermission} uses; absent outside a web application. */
    private final ObjectProvider<PermissionEvaluator> evaluator;

    /** Where the starter reads the gateway headers from; absent with the evaluator. */
    private final ObjectProvider<AuthzProperties> properties;

    /**
     * Whether the person of the current request holds the permission.
     *
     * @param permission  the permission code
     * @param legacyRoles the roles that held it before the permission model
     * @return {@code true} if the configured mode allows it
     */
    public boolean holds(final String permission, final String... legacyRoles) {
        final PermissionEvaluator available = evaluator.getIfAvailable();
        final AuthzProperties settings = properties.getIfAvailable();
        if (available == null || settings == null) {
            return false;
        }
        try {
            available.require(AuthzIdentity.current(settings.getHeaders()), permission, legacyRoles);
            return true;
        } catch (PermissionDeniedException denied) {
            return false;
        }
    }

    /**
     * Fails with the starter's 403 unless the person holds at least one of the two permissions.
     *
     * @param audit  whether the person holds the audit permission, already evaluated
     * @param reader the permission that opens it to its owner
     * @param roles  the legacy roles of the owner
     */
    public void requireAuditOr(final boolean audit, final String reader, final String... roles) {
        if (!audit && !holds(reader, roles)) {
            throw new PermissionDeniedException();
        }
    }
}
