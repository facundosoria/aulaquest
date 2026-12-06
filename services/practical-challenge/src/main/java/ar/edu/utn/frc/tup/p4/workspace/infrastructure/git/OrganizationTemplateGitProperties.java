package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git;

import lombok.Data;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Configuration of the institutional template Git integration owned by
 * Backoffice, bound from the {@code app.git} prefix next to
 * {@link WorkspaceGitProperties}. It carries the Gateway endpoint and the
 * service-token selectors used by the M2M adapter; it never holds credentials
 * and has no properties fallback for the production organization.
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.git")
public class OrganizationTemplateGitProperties {

    /**
     * Backoffice organization repository integration block.
     */
    private OrganizationRepository organizationRepository = new OrganizationRepository();

    /**
     * Backoffice endpoint and M2M token selectors of the organization repository
     * integration.
     */
    @Data
    public static class OrganizationRepository {

        /**
         * Gateway path of the resolved organization repository endpoint.
         */
        private String path = "/api/backoffice/git-integrations/organization-repository/resolved";

        /**
         * Service-token audience expected by Backoffice.
         */
        private String audience = "backoffice-service";

        /**
         * Service-token scope required to read the organization repository.
         */
        private String scope = "backoffice.git.organization-repository.read";
    }
}
