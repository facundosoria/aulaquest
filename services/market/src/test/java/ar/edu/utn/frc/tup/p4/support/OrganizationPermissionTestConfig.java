package ar.edu.utn.frc.tup.p4.support;

import ar.edu.utn.frc.tup.p4.authz.PermissionSnapshot;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.configs.MarketPermissions;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Set;
import java.util.UUID;

/**
 * Grants valid permissions in the caller organization for HTTP isolation tests.
 * Authorization succeeds first; persisted ownership must still prevent foreign access.
 * This replaces Users only, leaving the starter, controllers and repositories real.
 */
@TestConfiguration
public class OrganizationPermissionTestConfig {

    /**
     * Supplies all Market permissions for each mock request's organization.
     *
     * @return a permission source scoped to the authenticated test request
     */
    @Bean
    public PermissionSource permissionSource() {
        return userId -> {
            ServletRequestAttributes attributes = (ServletRequestAttributes) RequestContextHolder
                    .currentRequestAttributes();
            UUID organization = UUID.fromString(attributes.getRequest().getHeader(IdentityHeaders.ORGANIZATION_ID));
            return new PermissionSnapshot(userId, organization, 1L, Set.copyOf(MarketPermissions.ALL));
        };
    }
}
