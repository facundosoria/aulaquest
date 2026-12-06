package ar.edu.utn.frc.tup.p4.community.shared.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.ErrorTypes;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class OrganizationPolicyTest {

    @Test
    @DisplayName("An authenticated person without organization receives the generic not-found response")
    void personWithoutOrganizationFailsClosed() {
        final OrganizationPolicy policy = new OrganizationPolicy();
        final GatewayPrincipal person = GatewayPrincipal.person(UUID.randomUUID(), null, Set.of("STUDENT"));

        assertNotFound(() -> policy.forPerson(person));
    }

    @Test
    @DisplayName("An explicit organization is accepted without a default organization")
    void explicitOrganizationIsRequiredAndReturned() {
        final OrganizationPolicy policy = new OrganizationPolicy();

        assertThat(policy.require(TestOrganizations.ORGANIZATION_ID)).isEqualTo(TestOrganizations.ORGANIZATION_ID);
        assertThat(policy.forPerson(GatewayPrincipal.person(UUID.randomUUID(), TestOrganizations.ORGANIZATION_ID,
                Set.of("STUDENT")))).isEqualTo(TestOrganizations.ORGANIZATION_ID);
    }

    @Test
    @DisplayName("A missing organization uses the same generic not-found response")
    void missingOrganizationFailsClosed() {
        final OrganizationPolicy policy = new OrganizationPolicy();

        assertNotFound(() -> policy.require(null));
    }

    @Test
    @DisplayName("Organization mismatch uses the same generic not-found response")
    void mismatchUsesGenericNotFound() {
        final OrganizationPolicy policy = new OrganizationPolicy();

        assertNotFound(() -> policy.requireMatches(TestOrganizations.ORGANIZATION_ID,
                TestOrganizations.OTHER_ORGANIZATION_ID));
    }

    @Test
    @DisplayName("Multi-org mode controls row mismatch enforcement without supplying an organization")
    void rowGuardModesDoNotProvideAMissingOrganization() {
        final UUID userId = UUID.randomUUID();
        final UserIdentity owner = new UserIdentity(userId, TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT"));
        final OrganizationPolicy off = new OrganizationPolicy("off", null);
        final OrganizationPolicy shadow = new OrganizationPolicy("shadow", null);

        assertThatCode(() -> off.requirePersonOwns(owner, TestOrganizations.OTHER_ORGANIZATION_ID))
                .doesNotThrowAnyException();
        assertThatCode(() -> shadow.requirePersonOwns(owner, TestOrganizations.OTHER_ORGANIZATION_ID))
                .doesNotThrowAnyException();
        assertNotFound(() -> off.require(null));
        assertNotFound(() -> shadow.requirePersonOwns(
                new UserIdentity(userId, null, Set.of("STUDENT")), TestOrganizations.ORGANIZATION_ID));
    }

    @Test
    @DisplayName("Enforced multi-org mode rejects row mismatch with generic not-found")
    void enforcedMultiOrgModeRejectsRowMismatchWithNotFound() {
        final UUID userId = UUID.randomUUID();
        final UserIdentity owner = new UserIdentity(userId, TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT"));
        final OrganizationPolicy on = new OrganizationPolicy("on", null);

        assertNotFound(() -> on.requirePersonOwns(owner, TestOrganizations.OTHER_ORGANIZATION_ID));
    }

    private static void assertNotFound(final Runnable action) {
        assertThatThrownBy(action::run)
                .isInstanceOf(CommunityException.class)
                .hasMessage("Resource not found")
                .satisfies(failure -> {
                    final CommunityException exception = (CommunityException) failure;
                    assertThat(exception.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(exception.getType()).isEqualTo(ErrorTypes.NOT_FOUND);
                });
    }
}
