package ar.edu.utn.frc.tup.p4.community.shared.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Role helpers of {@link UserIdentity} other than the membership bypass. */
class UserIdentityRolesTest {

    private static final UUID USER = UUID.randomUUID();
    private static final UUID ORG = UUID.randomUUID();

    @Test
    @DisplayName("hasRole is null-safe when the gateway sent no roles")
    void hasRoleToleratesNullRoles() {
        assertThat(new UserIdentity(USER, ORG, null).hasRole("ADMIN")).isFalse();
    }

    @Test
    @DisplayName("Gateway-level staff includes PROFESSOR_READ_ONLY, unlike the cohort-level CommunityRole")
    void gatewayStaffIncludesReadOnlyProfessor() {
        // Deliberate difference: this check gates coarse "teaching staff" access, while
        // CommunityRole.isStaffOrAdmin() decides who may moderate inside a cohort.
        assertThat(new UserIdentity(USER, ORG, Set.of("PROFESSOR_READ_ONLY")).isStaffOrAdmin()).isTrue();
        assertThat(new UserIdentity(USER, ORG, Set.of("ADMIN")).isStaffOrAdmin()).isTrue();
        assertThat(new UserIdentity(USER, ORG, Set.of("STUDENT")).isStaffOrAdmin()).isFalse();
    }

    @Test
    @DisplayName("withRole adds the cohort role without mutating the original identity")
    void withRoleReturnsAnEnrichedCopy() {
        final UserIdentity original = new UserIdentity(USER, ORG, Set.of("STUDENT"));

        final UserIdentity enriched = original.withRole("PROFESSOR");

        assertThat(enriched.roles()).containsExactlyInAnyOrder("STUDENT", "PROFESSOR");
        assertThat(enriched.userId()).isEqualTo(USER);
        assertThat(enriched.organizationId()).isEqualTo(ORG);
        assertThat(original.roles()).containsExactly("STUDENT");
    }

    @Test
    @DisplayName("withRole ignores null and blank roles and copes with null role sets")
    void withRoleIgnoresEmptyRoles() {
        final UserIdentity original = new UserIdentity(USER, ORG, null);

        assertThat(original.withRole(null).roles()).isEmpty();
        assertThat(original.withRole("  ").roles()).isEmpty();
        assertThat(original.withRole("STUDENT").roles()).containsExactly("STUDENT");
    }

    @Test
    @DisplayName("The legacy constructor leaves the organization unset")
    void legacyConstructorHasNoOrganization() {
        assertThat(new UserIdentity(USER, Set.of("STUDENT")).organizationId()).isNull();
    }

    @Test
    @DisplayName("from(null) yields null instead of failing")
    void fromNullYieldsNull() {
        assertThat(UserIdentity.from(null)).isNull();
    }
}
