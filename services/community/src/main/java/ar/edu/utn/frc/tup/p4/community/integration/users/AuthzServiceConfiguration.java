package ar.edu.utn.frc.tup.p4.community.integration.users;

import ar.edu.utn.frc.tup.p4.authz.LegacyAuthorization;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Preserves Community's legacy role checks alongside the shared authorization
 * starter.
 */
@Configuration(proxyBeanMethods = false)
public class AuthzServiceConfiguration {

    /** Legacy role matching used by explicit role annotations. */
    private static final LegacyAuthorization HEADER_ROLES = LegacyAuthorization.headerRoles();

    /**
     * Preserves authenticated-route behavior while permissions are off.
     * @return legacy role matching, or authenticated identity for an empty role list
     */
    @Bean
    LegacyAuthorization communityLegacyAuthorization() {
        return (identity, legacyRoles) -> identity != null && identity.valid()
                && (legacyRoles == null || legacyRoles.length == 0
                        || HEADER_ROLES.allowed(identity, legacyRoles));
    }

}
