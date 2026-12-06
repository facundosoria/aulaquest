package ar.edu.utn.frc.tup.p4.configs.security;

import org.junit.jupiter.api.DisplayName;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;

/** SHADOW: the legacy roles still decide, the permissions are only compared. */
@TestPropertySource(properties = "authz.mode=shadow")
@Import(AbstractAuthorizationModeIntegrationTest.ModeTestConfiguration.class)
@DisplayName("Person routes with authz.mode=shadow")
class AuthorizationShadowModeIntegrationTest extends AbstractAuthorizationModeIntegrationTest {

    @Override
    int expectedForRoleWithoutPermissions() {
        return 200;
    }

    @Override
    int expectedForPermissionsWithoutRole() {
        return 403;
    }

    @Override
    boolean consultsThePermissionSource() {
        return true;
    }
}
