package com.utn.socialnotifications.notifications.iagovernance;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Exposes the role names the governance endpoints authorize against, so they can be aligned by
 * configuration instead of by recompiling (G02 HU2/6).
 *
 * <p>The gateway team owns the spelling of the docente role: the values of {@code X-User-Roles}
 * become {@code ROLE_*} verbatim, so a mismatch locks every docente out of the console. This bean
 * is resolved by the host authorization adapter when it processes governance permissions.
 */
@SuppressWarnings("PMD.CommentSize")
@Component("governanceRoles")
public class GovernanceRoles {

    /** Marker resolved by the host authorization adapter to the configured docente role. */
    public static final String DOCENTE_PERMISSION_ROLE = "@GOVERNANCE_DOCENTE";

    /** Role name a docente carries, without the ROLE_ prefix. */
    private final String docenteRole;

    /**
     * Creates the holder.
     *
     * @param configuredDocenteRole role name a docente carries.
     */
    public GovernanceRoles(@Value("${app.ia-governance.docente-role:PROFESSOR}") final String configuredDocenteRole) {
        this.docenteRole = configuredDocenteRole;
    }

    /**
     * Returns the role name a docente carries.
     *
     * @return the docente role name.
     */
    public String getDocenteRole() {
        return docenteRole;
    }
}
