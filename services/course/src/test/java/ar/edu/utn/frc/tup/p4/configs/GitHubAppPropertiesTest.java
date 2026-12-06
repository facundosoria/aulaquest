package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class GitHubAppPropertiesTest {

    @Test
    void defaultsAreDisabledAndUseGitHubCloudForInstallation() {
        GitHubAppProperties properties = new GitHubAppProperties();

        assertThat(properties.getSlug()).isEmpty();
        assertThat(properties.getInstallBaseUrl()).isEqualTo("https://github.com");
        assertThat(properties.isConfigured()).isFalse();
    }

    @Test
    void isConfiguredOnlyWhenTheAppSlugHasText() {
        GitHubAppProperties properties = new GitHubAppProperties();

        properties.setSlug("   ");
        assertThat(properties.isConfigured()).isFalse();

        properties.setSlug("tpi-course-app");
        assertThat(properties.isConfigured()).isTrue();
    }

    @Test
    void installBaseCanBeOverriddenForGitHubEnterprise() {
        GitHubAppProperties properties = new GitHubAppProperties();

        properties.setInstallBaseUrl("https://github.enterprise.test");

        assertThat(properties.getInstallBaseUrl()).isEqualTo("https://github.enterprise.test");
    }
}
