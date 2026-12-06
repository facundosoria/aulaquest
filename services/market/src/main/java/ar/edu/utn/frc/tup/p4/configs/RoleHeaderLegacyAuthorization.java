package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.authz.AuthzIdentity;
import ar.edu.utn.frc.tup.p4.authz.LegacyAuthorization;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import lombok.NoArgsConstructor;

import java.util.Set;

/**
 * The role decision of the {@code off} and {@code shadow} modes of the authz
 * starter, with the same reading of {@code X-User-Roles} as the gateway
 * identity filter: {@code PROFESSOR} and {@code ROLE_PROFESSOR} are the same
 * role, anything that is not a {@link UserRole} grants nothing, and {@code MS}
 * is never the role of a person. The starter's default compares the raw text,
 * which would report a difference with the {@code hasAnyRole} it replaces
 * for every {@code ROLE_}-prefixed header.
 */
@NoArgsConstructor
public final class RoleHeaderLegacyAuthorization implements LegacyAuthorization {

    /**
     * Tells whether a person holds one of the roles an endpoint accepted.
     *
     * @param identity gateway identity of the caller
     * @param legacyRoles role names the endpoint accepted, none for any valid person
     * @return {@code true} when the identity is valid and holds one of the roles
     */
    @Override
    public boolean allowed(AuthzIdentity identity, String... legacyRoles) {
        if (!identity.valid()) {
            return false;
        }
        if (legacyRoles.length == 0) {
            return true;
        }
        Set<UserRole> held = UserRole.fromHeader(String.join(",", identity.roles()));
        Set<UserRole> accepted = UserRole.fromHeader(String.join(",", legacyRoles));
        return held.stream().anyMatch(role -> role != UserRole.MS && accepted.contains(role));
    }
}
