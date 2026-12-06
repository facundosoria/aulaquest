package com.utn.socialnotifications.notifications.iagovernance;

import ar.edu.utn.frc.tup.p4.authz.LegacyAuthorization;
import java.util.Arrays;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Host adapter for the governance role configured by the gateway contract. */
@Configuration
public class GovernanceAuthorizationConfiguration {

    /**
     * Resolves the governance docente role marker in legacy authorization mode.
     *
     * @param governanceRoles configured docente role.
     * @return host-aware legacy role authorization.
     */
    @Bean
    @ConditionalOnMissingBean(LegacyAuthorization.class)
    public LegacyAuthorization governanceLegacyAuthorization(final GovernanceRoles governanceRoles) {
        final LegacyAuthorization headerRoles = LegacyAuthorization.headerRoles();
        return (identity, roles) -> {
            final String[] resolvedRoles = Arrays.stream(roles)
                    .map(role -> GovernanceRoles.DOCENTE_PERMISSION_ROLE.equals(role)
                            ? governanceRoles.getDocenteRole() : role)
                    .toArray(String[]::new);
            return headerRoles.allowed(identity, resolvedRoles);
        };
    }
}
