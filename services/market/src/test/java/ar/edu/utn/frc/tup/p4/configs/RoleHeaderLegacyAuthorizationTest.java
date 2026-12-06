package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.authz.AuthzIdentity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("RoleHeaderLegacyAuthorization: the role decision of off and shadow reads X-User-Roles like the gateway filter")
class RoleHeaderLegacyAuthorizationTest {

    private final RoleHeaderLegacyAuthorization legacy = new RoleHeaderLegacyAuthorization();

    private static AuthzIdentity identity(boolean valid, String... roles) {
        return new AuthzIdentity(UUID.randomUUID(), UUID.randomUUID(), Set.of(roles), false, valid, null, null, null);
    }

    @ParameterizedTest(name = "role token [{0}] satisfies PROFESSOR")
    @ValueSource(strings = {"PROFESSOR", "ROLE_PROFESSOR"})
    @DisplayName("A bare or ROLE_-prefixed role is the same role (the starter's default would only match the bare one)")
    void prefixedAndBareRolesAreTheSameRole(String token) {
        assertThat(legacy.allowed(identity(true, token), "PROFESSOR", "ADMIN")).isTrue();
    }

    @ParameterizedTest(name = "decoy [{0}] grants nothing")
    @ValueSource(strings = {"NOT_ADMIN", "SYSTEMS", "ADMINISTRATIVE", "GESTORA", "professor", "ROLE_ROLE_ADMIN", ""})
    @DisplayName("Anything that is not exactly a role grants nothing")
    void decoysGrantNothing(String token) {
        assertThat(legacy.allowed(identity(true, token), "PROFESSOR", "ADMIN", "GESTOR", "STUDENT")).isFalse();
    }

    @Test
    @DisplayName("MS is never the role of a person, even when an endpoint lists it")
    void msIsNotThePersonRole() {
        assertThat(legacy.allowed(identity(true, "MS"), "MS", "ADMIN")).isFalse();
        assertThat(legacy.allowed(identity(true, "ROLE_MS", "ADMIN"), "MS", "ADMIN")).isTrue();
    }

    @Test
    @DisplayName("One of several roles is enough, and a different role is not")
    void anyMatchSemantics() {
        assertThat(legacy.allowed(identity(true, "STUDENT", "GESTOR"), "ADMIN", "GESTOR")).isTrue();
        assertThat(legacy.allowed(identity(true, "STUDENT"), "ADMIN", "GESTOR")).isFalse();
    }

    @Test
    @DisplayName("An invalid identity (not a user, not a UUID) is denied whatever it claims")
    void invalidIdentityIsDenied() {
        assertThat(legacy.allowed(identity(false, "ADMIN"), "ADMIN")).isFalse();
        assertThat(legacy.allowed(identity(false), new String[0])).isFalse();
    }

    @Test
    @DisplayName("No listed roles means any valid person, and a person without roles is then allowed")
    void emptyRolesMeanAnyValidPerson() {
        assertThat(legacy.allowed(identity(true), new String[0])).isTrue();
    }

    @Test
    @DisplayName("A role list with only unknown names denies everybody (fails closed)")
    void unknownListedRolesDenyEverybody() {
        assertThat(legacy.allowed(identity(true, "ADMIN"), "ADMINN")).isFalse();
    }
}
