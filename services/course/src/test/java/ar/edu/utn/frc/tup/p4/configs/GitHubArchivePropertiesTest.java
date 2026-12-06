package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Binding of the settings of the download of a private repository. */
class GitHubArchivePropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Binding.class);

    @Test
    void fillsTheDefaults() {
        runner.run(context -> {
            GitHubArchiveProperties properties = context.getBean(GitHubArchiveProperties.class);
            assertThat(properties.maxBytes()).isEqualTo(25L * 1024 * 1024);
            assertThat(properties.timeout()).isEqualTo(Duration.ofSeconds(15));
            assertThat(properties.uploads()).isEqualTo(8);
        });
    }

    @Test
    void bindsEveryValue() {
        runner.withPropertyValues("app.git.github-repository.archive.max-bytes=1024",
                "app.git.github-repository.archive.timeout=PT30S",
                "app.git.github-repository.archive.uploads=2").run(context -> {
                    GitHubArchiveProperties properties = context.getBean(GitHubArchiveProperties.class);
                    assertThat(properties.maxBytes()).isEqualTo(1024L);
                    assertThat(properties.timeout()).isEqualTo(Duration.ofSeconds(30));
                    assertThat(properties.uploads()).isEqualTo(2);
                });
    }

    @Test
    void aValueThatIsNotPositiveFailsNamingTheProperty() {
        assertThatThrownBy(() -> new GitHubArchiveProperties(0L, null, null)).hasMessageContaining("max-bytes");
        assertThatThrownBy(() -> new GitHubArchiveProperties(null, Duration.ZERO, null))
                .hasMessageContaining("timeout");
        assertThatThrownBy(() -> new GitHubArchiveProperties(null, null, 0)).hasMessageContaining("uploads");
    }

    /** Registers only the settings under test. */
    @org.springframework.boot.context.properties.EnableConfigurationProperties(GitHubArchiveProperties.class)
    static class Binding {
    }
}
