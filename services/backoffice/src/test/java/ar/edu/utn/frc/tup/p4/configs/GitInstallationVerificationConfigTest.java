package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.administration.services.GitInstallationVerifier;
import ar.edu.utn.frc.tup.p4.administration.services.impl.GatewayGitInstallationVerifier;
import ar.edu.utn.frc.tup.p4.common.integration.ManagedRestClientBuilders;
import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenProvider;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * Wiring of the Practical Challenges installation verifier: the client and the
 * only verifier bean exist without requiring a provisioned service client.
 */
@Tag("unit")
@DisplayName("GitInstallationVerificationConfig")
class GitInstallationVerificationConfigTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(ManagedRestClientBuilders.class, T01ClientConfig.class,
                    GitInstallationVerificationConfig.class)
            .withBean(ServiceTokenProvider.class, () -> mock(ServiceTokenProvider.class));

    @Test
    @DisplayName("the context declares the verification client and the only verifier")
    void context_anyConfiguration_declaresClientAndVerifier() {
        // GIVEN / WHEN
        runner.run(context -> {
            // THEN
            assertThat(context).hasNotFailed();
            assertThat(context).hasBean(GitInstallationVerificationConfig.GIT_INSTALLATION_VERIFICATION_REST_CLIENT);
            assertThat(context).hasSingleBean(GitInstallationVerifier.class);
            assertThat(context.getBean(GitInstallationVerifier.class))
                    .isInstanceOf(GatewayGitInstallationVerifier.class);
        });
    }
}
