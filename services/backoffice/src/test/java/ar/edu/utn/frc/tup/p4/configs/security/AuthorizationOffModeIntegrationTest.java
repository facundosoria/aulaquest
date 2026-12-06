package ar.edu.utn.frc.tup.p4.configs.security;

import org.junit.jupiter.api.DisplayName;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;

/** OFF: the legacy roles decide and Users is never asked. */
@TestPropertySource(properties = "authz.mode=off")
@Import(AbstractAuthorizationModeIntegrationTest.ModeTestConfiguration.class)
@DisplayName("Person routes with authz.mode=off")
class AuthorizationOffModeIntegrationTest extends AbstractAuthorizationModeIntegrationTest {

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
        return false;
    }
}
