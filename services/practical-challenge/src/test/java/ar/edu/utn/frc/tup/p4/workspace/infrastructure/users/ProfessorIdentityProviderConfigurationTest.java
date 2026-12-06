package ar.edu.utn.frc.tup.p4.workspace.infrastructure.users;

import ar.edu.utn.frc.tup.p4.config.ServiceClientProperties;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ProfessorIdentityProvider;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class ProfessorIdentityProviderConfigurationTest {

    private final ProfessorIdentityProviderConfiguration configuration =
            new ProfessorIdentityProviderConfiguration();

    private final RestClient gateway = RestClient.builder().build();

    private final ServiceTokenClient tokens = mock(ServiceTokenClient.class);

    private final ServiceClientProperties properties =
            new ServiceClientProperties("https://gateway.test", "client", "unused");

    @Test
    void resolvesTheUsersContractInProductionInsteadOfFailingClosed() {
        ProfessorIdentityProvider provider = configuration.professorIdentityProvider(
                environment("prod", "users", false), "users", gateway, tokens, properties);

        assertThat(provider).isInstanceOf(HttpUsersProfessorIdentityProvider.class);
    }

    @Test
    void resolvesTheUsersContractOutsideProduction() {
        ProfessorIdentityProvider provider = configuration.professorIdentityProvider(
                environment(null, "users", false), "users", gateway, tokens, properties);

        assertThat(provider).isInstanceOf(HttpUsersProfessorIdentityProvider.class);
    }

    @Test
    void usesTheExplicitDemoFixtureOnlyOutsideProduction() {
        ProfessorIdentityProvider provider = configuration.professorIdentityProvider(
                environment(null, "mock", true), "mock", gateway, tokens, properties);

        assertThat(provider).isInstanceOf(MockProfessorIdentityProvider.class);
    }

    @Test
    void forbidsTheDemoFixtureInProductionEvenWhenEnabled() {
        ProfessorIdentityProvider provider = configuration.professorIdentityProvider(
                environment("prod", "mock", true), "mock", gateway, tokens, properties);

        assertThat(provider).isInstanceOf(UnavailableProfessorIdentityProvider.class);
    }

    @Test
    void failsClosedWhenTheMockIsNotEnabled() {
        ProfessorIdentityProvider provider = configuration.professorIdentityProvider(
                environment(null, "mock", false), "mock", gateway, tokens, properties);

        assertThat(provider).isInstanceOf(UnavailableProfessorIdentityProvider.class);
    }

    @Test
    void failsClosedForAnUnknownSource() {
        ProfessorIdentityProvider provider = configuration.professorIdentityProvider(
                environment(null, "unknown", true), "unknown", gateway, tokens, properties);

        assertThat(provider).isInstanceOf(UnavailableProfessorIdentityProvider.class);
    }

    private MockEnvironment environment(String profile, String source, boolean mockEnabled) {
        MockEnvironment environment = new MockEnvironment();
        environment.setProperty("app.git.identity-source", source);
        environment.setProperty(ProfessorIdentityProviderConfiguration.MOCK_ENABLED_PROPERTY,
                Boolean.toString(mockEnabled));
        if (profile != null) {
            environment.setActiveProfiles(profile);
        }
        return environment;
    }
}
