package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.authz.AuthzProblemFactory;
import ar.edu.utn.frc.tup.p4.authz.LegacyAuthorization;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Mercado's side of the authz starter. The starter declares each of these
 * beans only when the application has none, so declaring them here replaces
 * its defaults: the role decision of {@code off} and {@code shadow} and the
 * answer to a denial. The token the starter sends to Users is the shared
 * provider of {@link ServiceTokenConfig}.
 */
@Configuration
public class AuthzConfig {

    /**
     * Role decision of the {@code off} and {@code shadow} modes, read like the
     * gateway identity filter reads {@code X-User-Roles}.
     *
     * @return the decision
     */
    @Bean
    LegacyAuthorization authzLegacyAuthorization() {
        return new RoleHeaderLegacyAuthorization();
    }

    /**
     * Answer to a denial, in Mercado's error body.
     *
     * @return the factory the starter's exception handler uses
     */
    @Bean
    AuthzProblemFactory authzProblemFactory() {
        return new MarketAuthzProblemFactory();
    }
}
