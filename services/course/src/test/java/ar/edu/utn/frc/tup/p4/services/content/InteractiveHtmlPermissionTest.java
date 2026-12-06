package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.AuthzIdentity;
import ar.edu.utn.frc.tup.p4.authz.DecisionLogger;
import ar.edu.utn.frc.tup.p4.authz.LegacyAuthorization;
import ar.edu.utn.frc.tup.p4.authz.PermissionCache;
import ar.edu.utn.frc.tup.p4.authz.PermissionDeniedException;
import ar.edu.utn.frc.tup.p4.authz.PermissionEvaluator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class InteractiveHtmlPermissionTest {

    private ObjectProvider<PermissionEvaluator> evaluatorProvider;
    private ObjectProvider<AuthzProperties> propertiesProvider;
    private PermissionEvaluator evaluator;
    private AuthzProperties properties;
    private InteractiveHtmlPermission permission;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        evaluatorProvider = mock(ObjectProvider.class);
        propertiesProvider = mock(ObjectProvider.class);
        evaluator = mock(PermissionEvaluator.class);
        properties = new AuthzProperties();
        properties.setMode(AuthzProperties.Mode.ON);
        properties.setUsersBaseUrl("http://users");
        when(evaluatorProvider.getIfAvailable()).thenReturn(evaluator);
        when(propertiesProvider.getIfAvailable()).thenReturn(properties);
        permission = new InteractiveHtmlPermission(evaluatorProvider, propertiesProvider);
    }

    @Test
    void missingEvaluatorDeniesThePermission() {
        when(evaluatorProvider.getIfAvailable()).thenReturn(null);

        assertDenied();

        verifyNoInteractions(evaluator);
    }

    @Test
    void missingAuthzPropertiesDenyThePermission() {
        when(propertiesProvider.getIfAvailable()).thenReturn(null);

        assertDenied();

        verifyNoInteractions(evaluator);
    }

    @Test
    void missingOrNonEnforcingConfigurationDeniesThePermission() {
        properties.setMode(AuthzProperties.Mode.OFF);

        assertDenied();

        properties.setMode(AuthzProperties.Mode.ON);
        properties.setUsersBaseUrl(" ");
        assertDenied();
        verifyNoInteractions(evaluator);
    }

    @Test
    void servicePrincipalWithoutDeclaredScopesIsDeniedByTheCentralEvaluator() {
        PermissionEvaluator serviceEvaluator = new PermissionEvaluator(properties,
                mock(PermissionCache.class), LegacyAuthorization.headerRoles(), new DecisionLogger());
        AuthzIdentity service = new AuthzIdentity(null, null, Set.of(), false, true,
                null, null, null, "service", Set.of());

        assertThatThrownBy(() -> serviceEvaluator.require(service,
                ContentPermissions.INTERACTIVE_HTML_WRITE, new String[0], true))
                .isInstanceOf(PermissionDeniedException.class);
    }

    private void assertDenied() {
        assertThatThrownBy(permission::require)
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        exception -> org.assertj.core.api.Assertions.assertThat(exception.getStatusCode())
                                .isEqualTo(HttpStatus.FORBIDDEN));
    }
}
