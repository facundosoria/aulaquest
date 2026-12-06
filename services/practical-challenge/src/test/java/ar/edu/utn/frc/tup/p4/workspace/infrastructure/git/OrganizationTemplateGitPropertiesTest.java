package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class OrganizationTemplateGitPropertiesTest {

    @Test
    void carriesOnlyTheResolvedEndpointContractAndNeverACredential() {
        OrganizationTemplateGitProperties properties = new OrganizationTemplateGitProperties();

        assertThat(properties.getOrganizationRepository().getPath())
                .isEqualTo("/api/backoffice/git-integrations/organization-repository/resolved");
        assertThat(properties.getOrganizationRepository().getAudience()).isEqualTo("backoffice-service");
        assertThat(properties.getOrganizationRepository().getScope())
                .isEqualTo("backoffice.git.organization-repository.read");
    }
}
