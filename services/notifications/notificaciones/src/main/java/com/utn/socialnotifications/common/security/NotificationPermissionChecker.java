package com.utn.socialnotifications.common.security;

import ar.edu.utn.frc.tup.p4.authz.AuthzIdentity;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.PermissionDeniedException;
import ar.edu.utn.frc.tup.p4.authz.PermissionEvaluator;
import java.util.Objects;
import org.springframework.stereotype.Component;

/** Evaluates person permissions inside services that need a conditional authorization decision. */
@Component
public class NotificationPermissionChecker {

    private final PermissionEvaluator evaluator;
    private final AuthzProperties properties;

    public NotificationPermissionChecker(final PermissionEvaluator permissionEvaluator,
                                         final AuthzProperties authzProperties) {
        this.evaluator = Objects.requireNonNull(permissionEvaluator);
        this.properties = Objects.requireNonNull(authzProperties);
    }

    /**
     * Returns whether the current person has the requested permission, using the supplied legacy roles
     * only while the authorization starter is in its compatibility mode.
     *
     * @param permission permission code.
     * @param legacyRoles roles allowed by develop.
     * @return true when the caller is allowed.
     */
    public boolean hasPermission(final String permission, final String... legacyRoles) {
        try {
            evaluator.require(AuthzIdentity.current(properties.getHeaders()), permission, legacyRoles, false);
            return true;
        } catch (PermissionDeniedException denied) {
            return false;
        }
    }
}
