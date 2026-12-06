package ar.edu.utn.frc.tup.p4.configs.security;

import org.junit.jupiter.api.DisplayName;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;

/** ON: the permissions decide, the legacy roles no longer grant. */
@TestPropertySource(properties = "authz.mode=on")
@Import(AbstractAuthorizationModeIntegrationTest.ModeTestConfiguration.class)
@DisplayName("Person routes with authz.mode=on")
class AuthorizationOnModeIntegrationTest extends AbstractAuthorizationModeIntegrationTest {

    @Override
    int expectedForRoleWithoutPermissions() {
        return 403;
    }

    @Override
    int expectedForPermissionsWithoutRole() {
        return 200;
    }

    @Override
    boolean consultsThePermissionSource() {
        return true;
    }
}
