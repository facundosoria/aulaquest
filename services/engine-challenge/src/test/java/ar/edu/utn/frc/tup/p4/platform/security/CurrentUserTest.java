package ar.edu.utn.frc.tup.p4.platform.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.shared.error.OrganizationContextMissingException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

/** Verifies translation from Gateway authentication into the service identity value. */
class CurrentUserTest {

    private static final UUID USER_ID =
            UUID.fromString("11111111-1111-1111-1111-111111111111");

    @Test
    void createsAnAdministratorOnlyFromTheExactAdminAuthority() {
        var authentication = authentication(
                USER_ID.toString(), "ROLE_PROFESSOR", "ROLE_ADMIN");

        CurrentUser user = CurrentUser.from(authentication);

        assertThat(user.id()).isEqualTo(USER_ID);
        assertThat(user.admin()).isTrue();
    }

    @Test
    void doesNotPromoteSimilarOrLowercaseAuthorities() {
        assertThat(CurrentUser.from(authentication(
                USER_ID.toString(), "ADMIN", "ROLE_ADMINISTRATOR")).admin()).isFalse();
        assertThat(CurrentUser.from(authentication(
                USER_ID.toString(), "role_admin")).admin()).isFalse();
    }

    @Test
    void rejectsANonUuidPrincipalAsBadCredentials() {
        assertThatThrownBy(() -> CurrentUser.from(authentication("student-42", "ROLE_STUDENT")))
                .isInstanceOf(BadCredentialsException.class)
                .hasMessageContaining("X-User-Id");
    }

    @Test
    void createsStandardUserWhenNoAdminAuthorityIsPresent() {
        var authentication = authentication(USER_ID.toString(), "ROLE_STUDENT");

        CurrentUser user = CurrentUser.from(authentication);

        assertThat(user.id()).isEqualTo(USER_ID);
        assertThat(user.admin()).isFalse();
    }

    @Test
    void carriesTheOrganizationTheGatewaySent() {
        assertThat(CurrentUser.from(authentication(USER_ID.toString(), "ROLE_STUDENT")).organizationId())
                .isEqualTo(TestOrganizations.TEST_ORGANIZATION);
    }

    @Test
    void anAdminAdministersOnlyTheirOwnOrganization() {
        assertThat(new CurrentUser(USER_ID, true, TestOrganizations.TEST_ORGANIZATION).administers(TestOrganizations.TEST_ORGANIZATION)).isTrue();
        assertThat(new CurrentUser(USER_ID, true, TestOrganizations.TEST_ORGANIZATION).administers(TestOrganizations.OTHER)).isFalse();
        assertThat(new CurrentUser(USER_ID, false, TestOrganizations.TEST_ORGANIZATION).administers(TestOrganizations.TEST_ORGANIZATION)).isFalse();
    }

    @Test
    void rejectsAPersonWithoutOrganizationInsteadOfAssumingOne() {
        var withoutOrganization = authentication(USER_ID.toString(), "ROLE_ADMIN");
        withoutOrganization.setDetails(GatewayPrincipal.user(null));
        var withoutDetails = new UsernamePasswordAuthenticationToken(
                USER_ID.toString(), null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));

        assertThatThrownBy(() -> CurrentUser.from(withoutOrganization))
                .isInstanceOf(OrganizationContextMissingException.class);
        assertThatThrownBy(() -> CurrentUser.from(withoutDetails))
                .isInstanceOf(OrganizationContextMissingException.class);
    }

    private UsernamePasswordAuthenticationToken authentication(
            String principal, String... authorities) {
        var authentication = new UsernamePasswordAuthenticationToken(
                principal,
                null,
                List.of(authorities).stream().map(SimpleGrantedAuthority::new).toList());
        authentication.setDetails(GatewayPrincipal.user(TestOrganizations.TEST_ORGANIZATION));
        return authentication;
    }
}
