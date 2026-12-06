package ar.edu.utn.frc.tup.p4.config;

import ar.edu.utn.frc.tup.p4.authz.HttpPermissionSource;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;

/** Verifies the prod-style Users authz configuration starts with the host-owned refreshable token provider. */
@SpringBootTest(properties = {
        "authz.mode=on",
        "authz.users-base-url=http://users.test",
        "authz.service-token.url=http://users.test/public/auth/token",
        "authz.service-token.client-id=practical-challenge-service",
        "authz.service-token.client-secret=test-secret"
})
class AuthzServiceTokenConfigurationTest {

    @Autowired
    private ApplicationContext context;

    @Test
    void configuredUsersAuthzSharesOneRefreshableProviderWithTheOutboundClients() {
        assertThat(context.getBeansOfType(ServiceTokenProvider.class)).hasSize(1);
        assertThat(context.getBean(ServiceTokenProvider.class)).isInstanceOf(RefreshingServiceTokenProvider.class);
        assertThat(context.getBean(PermissionSource.class)).isInstanceOf(HttpPermissionSource.class);
    }
}
