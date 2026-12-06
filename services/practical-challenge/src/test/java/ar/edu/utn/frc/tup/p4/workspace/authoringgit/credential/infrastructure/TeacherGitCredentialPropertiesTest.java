package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Defaults and validation of the teacher Git credential configuration. The
 * approved long-lived credential TTL is 180 days, configurable and without
 * automatic refresh.
 */
class TeacherGitCredentialPropertiesTest {

    @Test
    void defaultsAreTheApprovedOnes() {
        TeacherGitCredentialProperties properties = new TeacherGitCredentialProperties(null, null, null, null);

        assertThat(properties.bootstrapTtl()).isEqualTo(Duration.ofMinutes(5));
        assertThat(properties.credentialTtl()).isEqualTo(Duration.ofDays(180));
        assertThat(properties.baseUrl()).isEmpty();
        assertThat(properties.exchange().maxAttemptsPerSource()).isEqualTo(10);
        assertThat(properties.exchange().maxAttemptsGlobal()).isEqualTo(100);
        assertThat(properties.exchange().window()).isEqualTo(Duration.ofMinutes(1));
        assertThat(properties.exchange().sourceHeader()).isEqualTo("X-Forwarded-For");
    }

    @Test
    void rejectsNonPositiveDurations() {
        assertThatThrownBy(() -> new TeacherGitCredentialProperties(Duration.ZERO, Duration.ofDays(180), "",
                new TeacherGitCredentialProperties.Exchange(10, 100, Duration.ofMinutes(1), "X-Forwarded-For")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("bootstrap-ttl");
        assertThatThrownBy(() -> new TeacherGitCredentialProperties(Duration.ofMinutes(5), Duration.ofDays(-1), "",
                new TeacherGitCredentialProperties.Exchange(10, 100, Duration.ofMinutes(1), "X-Forwarded-For")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("credential-ttl");
    }

    @Test
    void rejectsAnExchangeWithoutAttemptOrWindowLimits() {
        assertThatThrownBy(() -> new TeacherGitCredentialProperties(Duration.ofMinutes(5), Duration.ofDays(180), "",
                new TeacherGitCredentialProperties.Exchange(0, 100, Duration.ofMinutes(1), "X-Forwarded-For")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("max-attempts-per-source");
        assertThatThrownBy(() -> new TeacherGitCredentialProperties(Duration.ofMinutes(5), Duration.ofDays(180), "",
                new TeacherGitCredentialProperties.Exchange(10, 0, Duration.ofMinutes(1), "X-Forwarded-For")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("max-attempts-global");
        assertThatThrownBy(() -> new TeacherGitCredentialProperties(Duration.ofMinutes(5), Duration.ofDays(180), "",
                new TeacherGitCredentialProperties.Exchange(10, 100, Duration.ZERO, "X-Forwarded-For")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("window");
    }
}
