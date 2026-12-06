package ar.edu.utn.frc.tup.p4.config;

import ar.edu.utn.frc.tup.p4.authz.AuthzIdentity;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class GatewayLegacyAuthorizationTest {

    private final GatewayLegacyAuthorization authorization = new GatewayLegacyAuthorization();

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void allowsWhenGatewayAuthenticationHasRequiredRole() {
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated("10000000-0000-4000-8000-000000000001", null,
                        Set.of(new SimpleGrantedAuthority("ROLE_PROFESSOR"))));

        assertThat(authorization.allowed(identity(false, true), new String[] {"PROFESSOR"})).isTrue();
    }

    @Test
    void deniesWhenTheGatewayAuthenticationLacksTheRequiredRole() {
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated("user-1", null,
                        Set.of(new SimpleGrantedAuthority("ROLE_STUDENT"))));

        assertThat(authorization.allowed(identity(false, true), new String[] {"PROFESSOR"})).isFalse();
    }

    @Test
    void deniesWithoutGatewayAuthentication() {
        assertThat(authorization.allowed(identity(false, true), new String[] {"PROFESSOR"})).isFalse();
    }

    private AuthzIdentity identity(boolean excluded, boolean valid) {
        return new AuthzIdentity(null, null, Set.of(), excluded, valid, null, null, null);
    }
}
