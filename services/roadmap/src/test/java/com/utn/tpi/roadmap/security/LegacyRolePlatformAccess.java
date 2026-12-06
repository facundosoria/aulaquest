package com.utn.tpi.roadmap.security;

import org.springframework.boot.test.context.TestComponent;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Test double of {@link PlatformAccess} that answers like the starter in legacy mode:
 * {@code roadmap.cohort.read} is held by ADMIN and GESTOR, {@code roadmap.cohort-admin.read} by ADMIN.
 */
@TestComponent
public class LegacyRolePlatformAccess extends PlatformAccess {

    /** Creates the double; the permission markers are never invoked. */
    public LegacyRolePlatformAccess() {
        super(null);
    }

    @Override
    public boolean isPlatformStaff() {
        return has("ADMIN") || has("GESTOR");
    }

    @Override
    public boolean isCohortManager() {
        return has("ADMIN") || has("GESTOR");
    }

    @Override
    public boolean isCohortAdmin() {
        return has("ADMIN");
    }

    @Override
    public boolean isStudentsProgressReader() {
        return has("ADMIN") || has("PROFESSOR");
    }

    @Override
    public boolean isGraphEditor() {
        return has("ADMIN") || has("GESTOR") || has("PROFESSOR");
    }

    @Override
    public boolean isStudentSelf() {
        return has("STUDENT");
    }

    private static boolean has(String role) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getAuthorities().stream()
                .anyMatch(authority -> ("ROLE_" + role).equals(authority.getAuthority()));
    }
}
