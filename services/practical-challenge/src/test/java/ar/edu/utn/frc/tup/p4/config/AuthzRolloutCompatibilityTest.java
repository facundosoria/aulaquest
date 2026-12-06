package ar.edu.utn.frc.tup.p4.config;

import ar.edu.utn.frc.tup.p4.authz.AuthzIdentity;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.DecisionLogger;
import ar.edu.utn.frc.tup.p4.authz.PermissionCache;
import ar.edu.utn.frc.tup.p4.authz.PermissionDeniedException;
import ar.edu.utn.frc.tup.p4.authz.PermissionEvaluator;
import ar.edu.utn.frc.tup.p4.authz.PermissionSnapshot;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import ar.edu.utn.frc.tup.p4.authz.UsersUnavailableException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Clock;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Locks the host's rollout behavior against the actual vendored authorization starter. */
class AuthzRolloutCompatibilityTest {
    private static final UUID USER = UUID.fromString("10000000-0000-4000-8000-000000000001");
    private static final UUID ORGANIZATION = UUID.fromString("7e570000-0000-4000-8000-000000000001");
    private static final String PERMISSION = "practical-challenge.challenge.write";
    private final AuthzProperties properties = new AuthzProperties();
    private final PermissionSource source = mock(PermissionSource.class);

    @AfterEach
    void clearsCallerSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @ParameterizedTest
    @CsvSource({"OFF,true,false,true", "OFF,false,true,false", "OFF,true,true,true", "OFF,false,false,false",
            "SHADOW,true,false,true", "SHADOW,false,true,false", "SHADOW,true,true,true", "SHADOW,false,false,false",
            "ON,true,false,false", "ON,false,true,true", "ON,true,true,true", "ON,false,false,false"})
    void onlyOnReplacesLegacyRoleDecisions(AuthzProperties.Mode mode, boolean role, boolean permission, boolean allowed) {
        properties.setMode(mode);
        if (mode != AuthzProperties.Mode.OFF) {
            when(source.load(USER)).thenReturn(new PermissionSnapshot(USER, ORGANIZATION, 1,
                    permission ? Set.of(PERMISSION) : Set.of()));
        }

        require(identity(role, ORGANIZATION.toString()), allowed);

        if (mode == AuthzProperties.Mode.OFF) {
            verifyNoInteractions(source);
        }
    }

    @Test
    void legacyGatewayWithoutOrganizationStillUsesRolesWithoutCallingUsers() {
        require(identity(true, null), true);
        verifyNoInteractions(source);
    }

    @ParameterizedTest
    @EnumSource(value = AuthzProperties.Mode.class, names = {"SHADOW", "ON"})
    void usersOutageNeverBecomesAPermissionGrant(AuthzProperties.Mode mode) {
        properties.setMode(mode);
        when(source.load(USER)).thenThrow(new UsersUnavailableException());

        require(identity(true, ORGANIZATION.toString()), mode == AuthzProperties.Mode.SHADOW);
    }

    @Test
    void onRejectsPermissionSnapshotsFromAnotherOrganization() {
        properties.setMode(AuthzProperties.Mode.ON);
        when(source.load(USER)).thenReturn(new PermissionSnapshot(USER, UUID.randomUUID(), 1, Set.of(PERMISSION)));

        require(identity(true, ORGANIZATION.toString()), false);
    }

    @ParameterizedTest
    @ValueSource(strings = {"service", "assessment"})
    void nonPersonPrincipalsRemainOutsidePersonPermissionLookup(String principalType) {
        properties.setMode(AuthzProperties.Mode.ON);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Principal-Type", principalType);

        require(AuthzIdentity.from(request, properties.getHeaders()), "assessment".equals(principalType));
        verifyNoInteractions(source);
    }

    private AuthzIdentity identity(boolean professor, String organization) {
        String role = professor ? "PROFESSOR" : "STUDENT";
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                USER.toString(), null, List.of(new SimpleGrantedAuthority("ROLE_" + role))));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Principal-Type", "user");
        request.addHeader("X-User-Id", USER.toString());
        request.addHeader("X-User-Roles", role);
        if (organization != null) {
            request.addHeader("X-Organization-Id", organization);
        }
        return AuthzIdentity.from(request, properties.getHeaders());
    }

    private void require(AuthzIdentity identity, boolean allowed) {
        PermissionEvaluator evaluator = new PermissionEvaluator(properties,
                new PermissionCache(source, Clock.systemUTC(), properties.getCache()),
                new GatewayLegacyAuthorization(), new DecisionLogger());
        if (allowed) {
            assertThatCode(() -> evaluator.require(identity, PERMISSION, new String[]{"PROFESSOR"})).doesNotThrowAnyException();
        } else {
            assertThatThrownBy(() -> evaluator.require(identity, PERMISSION, new String[]{"PROFESSOR"}))
                    .isInstanceOf(PermissionDeniedException.class);
        }
    }
}
