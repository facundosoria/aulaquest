package ar.edu.utn.frc.tup.p4.workspace.infrastructure.users;

import ar.edu.utn.frc.tup.p4.workspace.application.port.StudentIdentityProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/** Selects a fresh Users identity source with production fail-closed behavior. */
@Configuration(proxyBeanMethods = false)
public final class StudentIdentityProviderConfiguration {

    /** Property that enables deterministic, non-production identity fixtures. */
    public static final String MOCK_ENABLED_PROPERTY = "app.git.student-record-number.mock-enabled";
    /** Identity source that uses the Users HTTP contract. */
    private static final String USERS_SOURCE = "users";
    /** Identity source that uses deterministic local fixtures. */
    private static final String MOCK_SOURCE = "mock";

    /**
     * Selects the identity provider from the active profile and configuration.
     * @param environment Spring environment
     * @param source configured identity source
     * @param usersProvider production HTTP adapter when loaded
     * @return mock provider only when explicitly enabled outside prod;
     *         otherwise the unavailable provider
     */
    @Bean
    public StudentIdentityProvider studentIdentityProvider(Environment environment,
            @Value("${app.git.identity-source:users}") String source,
            ObjectProvider<HttpUsersStudentIdentityProvider> usersProvider) {
        if (USERS_SOURCE.equals(source)) {
            HttpUsersStudentIdentityProvider users = usersProvider.getIfAvailable();
            return users == null ? new UnavailableStudentIdentityProvider() : users;
        }
        boolean mockEnabled = environment.getProperty(MOCK_ENABLED_PROPERTY, Boolean.class, false);
        if (environment.acceptsProfiles(org.springframework.core.env.Profiles.of("prod"))) {
            return new UnavailableStudentIdentityProvider();
        }
        if (MOCK_SOURCE.equals(source) && mockEnabled) {
            return new MockStudentIdentityProvider();
        }
        return new UnavailableStudentIdentityProvider();
    }
}
