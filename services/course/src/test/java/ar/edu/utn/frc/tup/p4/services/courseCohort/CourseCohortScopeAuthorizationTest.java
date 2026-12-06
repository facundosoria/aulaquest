package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.PermissionEvaluator;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CourseCohortScopeAuthorizationTest {

    @Test
    void offModeUsesSameRoleFallbackWhetherEvaluatorIsAvailableOrNot() {
        CurrentUserProvider userProvider = mock(CurrentUserProvider.class);
        ObjectProvider<PermissionEvaluator> evaluator = mock(ObjectProvider.class);
        ObjectProvider<PermissionEvaluator> missingEvaluator = mock(ObjectProvider.class);
        ObjectProvider<AuthzProperties> propertiesProvider = mock(ObjectProvider.class);
        PermissionEvaluator permissionEvaluator = mock(PermissionEvaluator.class);
        AuthzProperties properties = new AuthzProperties();
        properties.setMode(AuthzProperties.Mode.OFF);
        when(propertiesProvider.getIfAvailable()).thenReturn(properties);
        when(evaluator.getIfAvailable()).thenReturn(permissionEvaluator);
        when(missingEvaluator.getIfAvailable()).thenReturn(null);
        when(userProvider.hasRole("ADMIN")).thenReturn(true);
        CourseCohortScopeAuthorization withEvaluator =
                new CourseCohortScopeAuthorization(userProvider, evaluator, propertiesProvider);
        CourseCohortScopeAuthorization withoutEvaluator =
                new CourseCohortScopeAuthorization(userProvider, missingEvaluator, propertiesProvider);

        assertTrue(withEvaluator.canWriteAnyCohortContent());
        assertTrue(withoutEvaluator.canWriteAnyCohortContent());
        assertFalse(withEvaluator.canManageAnyCohort());
        assertFalse(withoutEvaluator.canManageAnyCohort());
    }

    @Test
    void enforcingModeFailsClosedWhenThePermissionEvaluatorIsUnavailable() {
        CurrentUserProvider userProvider = mock(CurrentUserProvider.class);
        ObjectProvider<PermissionEvaluator> evaluator = mock(ObjectProvider.class);
        ObjectProvider<AuthzProperties> propertiesProvider = mock(ObjectProvider.class);
        AuthzProperties properties = new AuthzProperties();
        properties.setMode(AuthzProperties.Mode.ON);
        when(propertiesProvider.getIfAvailable()).thenReturn(properties);
        when(userProvider.hasRole("ADMIN")).thenReturn(true);
        when(evaluator.getIfAvailable()).thenReturn(null);
        CourseCohortScopeAuthorization authorization =
                new CourseCohortScopeAuthorization(userProvider, evaluator, propertiesProvider);

        assertFalse(authorization.canWriteAnyCohortContent());
    }
}
