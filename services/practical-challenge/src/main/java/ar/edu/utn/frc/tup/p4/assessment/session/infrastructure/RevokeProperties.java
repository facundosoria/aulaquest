package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.Set;

/**
 * Roles allowed to revoke the session of another person (SES-007). Mock M6:
 * the role names are pending T01, so they are a setting.
 * @param revokeRoles role names, such as ADMIN and GESTOR
 */
@ConfigurationProperties(prefix = "app.assessment")
public record RevokeProperties(@DefaultValue({"ADMIN", "GESTOR"}) Set<String> revokeRoles) {

    /** Validates the roles at startup. */
    public RevokeProperties {
        if (revokeRoles.isEmpty() || revokeRoles.stream().anyMatch(role -> role.isBlank())) {
            throw new IllegalArgumentException("app.assessment.revoke-roles needs at least one role name");
        }
        revokeRoles = Set.copyOf(revokeRoles);
    }
}
