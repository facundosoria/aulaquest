package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("ServiceCallerGuard: persons are the starter's, a service needs MS")
class ServiceCallerGuardTest {

    private final ServiceCallerGuard guard = new ServiceCallerGuard();

    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    private static void requestOf(String principalType) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (principalType != null) {
            request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, principalType);
        }
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    private static Authentication holding(String... authorities) {
        return UsernamePasswordAuthenticationToken.authenticated("caller", null,
                java.util.Arrays.stream(authorities).map(SimpleGrantedAuthority::new).toList());
    }

    @Test
    @DisplayName("A person passes whatever authorities they hold: their permission is decided elsewhere")
    void personPasses() {
        requestOf("user");
        assertThat(guard.permits(holding("ROLE_STUDENT"))).isTrue();
        assertThat(guard.permits(holding())).isTrue();
    }

    @Test
    @DisplayName("A service with the MS scope passes")
    void serviceWithMsPasses() {
        requestOf("service");
        assertThat(guard.permits(holding("ROLE_MS", "market.catalog.read"))).isTrue();
    }

    @Test
    @DisplayName("A service without MS is stopped, also when it holds scopes or another role-looking scope")
    void serviceWithoutMsIsStopped() {
        requestOf("service");
        assertThat(guard.permits(holding())).isFalse();
        assertThat(guard.permits(holding("market.catalog.read", "MS"))).isFalse();
        assertThat(guard.permits(holding("ROLE_ADMIN"))).isFalse();
    }

    @Test
    @DisplayName("Without a request, or without a principal type of a person, only MS gets through")
    void failsClosedWithoutARequest() {
        assertThat(guard.permits(holding("ROLE_STUDENT"))).isFalse();
        assertThat(guard.permits(holding("ROLE_MS"))).isTrue();
        assertThat(guard.permits(null)).isFalse();
    }

    @Test
    @DisplayName("personsOnly lets a person through and stops every service, also the one with MS")
    void personsOnlyStopsEveryService() {
        requestOf("user");
        assertThat(guard.personsOnly()).isTrue();

        requestOf("service");
        assertThat(guard.personsOnly()).isFalse();
    }

    @Test
    @DisplayName("personsOnly fails closed without a request")
    void personsOnlyFailsClosedWithoutARequest() {
        assertThat(guard.personsOnly()).isFalse();
    }

    @Test
    @DisplayName("The expressions are the ones the guard bean answers to")
    void expressionsNameTheBean() {
        assertThat(ServiceCallerGuard.PRE_AUTHORIZE).startsWith("@serviceCallerGuard.").contains("permits(");
        assertThat(ServiceCallerGuard.PERSONS_ONLY).startsWith("@serviceCallerGuard.").contains("personsOnly(");
    }

    @Test
    @DisplayName("A request without X-Principal-Type counts as a person: the starter denies it as missing context")
    void missingPrincipalTypeCountsAsAPerson() {
        requestOf(null);
        assertThat(guard.permits(holding("ROLE_STUDENT"))).isTrue();
    }
}
