package ar.edu.utn.frc.tup.p4.assessment.git.infrastructure;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/** Startup validation of the proxy configuration. */
class AssessmentGitPropertiesTest {

    private static AssessmentGitProperties valid() {
        return new AssessmentGitProperties("https://github.com", Duration.ofSeconds(60), 1024L, 128,
                Duration.ofSeconds(2), Duration.ofSeconds(120));
    }

    @Test
    void holdsTheConfiguredValues() {
        AssessmentGitProperties properties = valid();

        assertThat(properties.upstreamBaseUrl()).isEqualTo("https://github.com");
        assertThat(properties.maxPackBytes()).isEqualTo(1024L);
        assertThat(properties.observationBytes()).isEqualTo(128);
    }

    @Test
    void rejectsInvalidValues() {
        assertThatIllegalArgumentException().isThrownBy(() -> new AssessmentGitProperties(
                " ", Duration.ofSeconds(60), 1024L, 128, Duration.ofSeconds(2), Duration.ofSeconds(120)));
        assertThatIllegalArgumentException().isThrownBy(() -> new AssessmentGitProperties(
                "https://github.com", Duration.ZERO, 1024L, 128, Duration.ofSeconds(2), Duration.ofSeconds(120)));
        assertThatIllegalArgumentException().isThrownBy(() -> new AssessmentGitProperties(
                "https://github.com", Duration.ofSeconds(60), 0L, 128, Duration.ofSeconds(2), Duration.ofSeconds(120)));
        assertThatIllegalArgumentException().isThrownBy(() -> new AssessmentGitProperties(
                "https://github.com", Duration.ofSeconds(60), 1024L, 0, Duration.ofSeconds(2), Duration.ofSeconds(120)));
        assertThatIllegalArgumentException().isThrownBy(() -> new AssessmentGitProperties(
                "https://github.com", Duration.ofSeconds(60), 1024L, 128, Duration.ZERO, Duration.ofSeconds(120)));
    }
}
