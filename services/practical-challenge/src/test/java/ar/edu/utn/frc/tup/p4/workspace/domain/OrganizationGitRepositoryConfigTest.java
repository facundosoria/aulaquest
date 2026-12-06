package ar.edu.utn.frc.tup.p4.workspace.domain;

import org.junit.jupiter.api.Test;

import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;

class OrganizationGitRepositoryConfigTest {

    @Test
    void convertsToACourseConfigPreservingThePinnedInstallation() {
        OrganizationGitRepositoryConfig global = new OrganizationGitRepositoryConfig(GitProviderType.GITHUB,
                "global-org", URI.create("https://api.github.com"), 123L);

        GitCourseConfig converted = global.asCourseConfig();

        assertThat(converted.providerType()).isEqualTo(GitProviderType.GITHUB);
        assertThat(converted.organizationOrGroup()).isEqualTo("global-org");
        assertThat(converted.baseUrl()).isEqualTo("https://api.github.com");
        assertThat(converted.installationId()).isEqualTo(123L);
    }

    @Test
    void courseConfigKeepsANullInstallationForOrganizationDiscovery() {
        GitCourseConfig config = new GitCourseConfig(GitProviderType.GITHUB, "cohort-org",
                "https://api.github.com");

        assertThat(config.installationId()).isNull();
    }
}
