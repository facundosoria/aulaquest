package ar.edu.utn.frc.tup.p4.workspace.infrastructure.users;

import ar.edu.utn.frc.tup.p4.config.ServiceClientProperties;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ProfessorIdentityProvider;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.web.client.RestClient;

/** Selects a fresh Users identity source; production fails closed. */
@Configuration(proxyBeanMethods = false)
public final class ProfessorIdentityProviderConfiguration {

    /** Property that enables deterministic, non-production identity fixtures. */
    public static final String MOCK_ENABLED_PROPERTY = "app.git.student-record-number.mock-enabled";

    /** Identity source that uses the Users HTTP contract. */
    private static final String USERS_SOURCE = "users";

    /** Identity source that uses deterministic local fixtures. */
    private static final String MOCK_SOURCE = "mock";

    /**
     * @param environment Spring environment
     * @param source configured identity source
     * @param gatewayClient gateway HTTP client
     * @param tokens service token provider
     * @param properties gateway configuration
     * @return the Users adapter or an enabled non-prod mock
     */
    @Bean
    public ProfessorIdentityProvider professorIdentityProvider(Environment environment,
            @Value("${app.git.identity-source:users}") String source,
            @Qualifier("gatewayRestClient") RestClient gatewayClient,
            ServiceTokenClient tokens, ServiceClientProperties properties) {
        if (USERS_SOURCE.equals(source)) {
            return new HttpUsersProfessorIdentityProvider(gatewayClient, tokens, properties);
        }
        boolean mockEnabled = environment.getProperty(MOCK_ENABLED_PROPERTY, Boolean.class, false);
        if (environment.acceptsProfiles(Profiles.of("prod"))) {
            return new UnavailableProfessorIdentityProvider();
        }
        if (MOCK_SOURCE.equals(source) && mockEnabled) {
            return new MockProfessorIdentityProvider();
        }
        return new UnavailableProfessorIdentityProvider();
    }
}
