package ar.edu.utn.frc.tup.p4.community.integration.users;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.authz.AuthzIdentity;
import ar.edu.utn.frc.tup.p4.authz.LegacyAuthorization;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AuthzServiceConfigurationTest {

    private final LegacyAuthorization authorization = new AuthzServiceConfiguration()
            .communityLegacyAuthorization();

    @Test
    @DisplayName("An empty legacy role list preserves authenticated-only routes")
    void emptyRolesAllowAValidIdentity() {
        final AuthzIdentity identity = identity(Set.of(), true);

        assertThat(authorization.allowed(identity, new String[0])).isTrue();
    }

    @Test
    @DisplayName("Explicit legacy roles still require a matching gateway role")
    void explicitRolesRequireMatch() {
        final AuthzIdentity student = identity(Set.of("STUDENT"), true);

        assertThat(authorization.allowed(student, new String[] {"STUDENT", "ADMIN"})).isTrue();
        assertThat(authorization.allowed(student, new String[] {"ADMIN"})).isFalse();
    }

    @Test
    @DisplayName("A missing identity is never accepted")
    void invalidIdentityIsRejected() {
        assertThat(authorization.allowed(identity(Set.of(), false), new String[0])).isFalse();
    }

    private static AuthzIdentity identity(final Set<String> roles, final boolean valid) {
        return new AuthzIdentity(UUID.randomUUID(), TestOrganizations.ORGANIZATION_ID,
                roles, false, valid, null, null, null);
    }
}
