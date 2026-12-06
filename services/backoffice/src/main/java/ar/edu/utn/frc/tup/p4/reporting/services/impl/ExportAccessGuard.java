package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import lombok.NoArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Caller checks of the HU09 exports: who is calling and who may access a job.
 */
@Component
@NoArgsConstructor
public class ExportAccessGuard {

    /** Role name for administrator. */
    private static final String ROLE_ADMIN = "ROLE_ADMIN";

    /**
     * Authenticated caller of the current request.
     *
     * @return the caller
     * @throws AccessDeniedException when nobody is authenticated
     */
    public Authentication currentCaller() {
        final Authentication caller = SecurityContextHolder.getContext().getAuthentication();
        if (caller == null || !caller.isAuthenticated()) {
            throw new AccessDeniedException("Caller is not authenticated");
        }
        return caller;
    }

    /**
     * Whether the caller holds the ADMIN role, with or without the ROLE_ prefix.
     *
     * @param caller the authenticated caller
     * @return true for an administrator
     */
    public boolean isAdmin(final Authentication caller) {
        if (caller == null || caller.getAuthorities() == null) {
            return false;
        }
        return caller.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(a -> ROLE_ADMIN.equalsIgnoreCase(a) || ROLE_ADMIN.equalsIgnoreCase("ROLE_" + a));
    }

    /**
     * Lets only an ADMIN or the user who requested the job access it.
     *
     * @param requesterId the user who requested the job
     * @param caller the authenticated caller
     * @throws AccessDeniedException when the caller is neither
     */
    public void checkJobAccess(final String requesterId, final Authentication caller) {
        if (!isAdmin(caller) && !requesterId.equals(caller.getName())) {
            throw new AccessDeniedException("Access denied: You can only access your own export jobs");
        }
    }
}
