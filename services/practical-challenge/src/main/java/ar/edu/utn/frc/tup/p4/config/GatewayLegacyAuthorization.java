package ar.edu.utn.frc.tup.p4.config;

import ar.edu.utn.frc.tup.p4.authz.AuthzIdentity;
import ar.edu.utn.frc.tup.p4.authz.LegacyAuthorization;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Arrays;

/**
 * Mirrors existing role checks while permissions are off or in shadow mode.
 */
@SuppressWarnings("PMD.AtLeastOneConstructor")
public final class GatewayLegacyAuthorization implements LegacyAuthorization {

    @Override
    public boolean allowed(AuthzIdentity identity, String[] roles) {
        if (identity.excluded()) {
            return false;
        }
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            return false;
        }
        return roles.length == 0 || Arrays.stream(roles).anyMatch(role -> authentication.getAuthorities().stream()
                .anyMatch(authority -> ("ROLE_" + role).equals(authority.getAuthority())));
    }
}
