package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.support.SessionPropertiesFixture;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.Duration;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AssessmentPropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(PropertiesOnly.class);

    @Configuration
    @EnableConfigurationProperties(AssessmentProperties.class)
    static class PropertiesOnly {
    }

    @Test
    void bindsTheContractDefaultsWhenNothingIsConfigured() {
        runner.run(context -> {
            AssessmentProperties properties = context.getBean(AssessmentProperties.class);

            assertThat(properties.pairingCodeTtl()).isEqualTo(Duration.ofMinutes(5));
            assertThat(properties.launchScheme()).isEqualTo("tpi-assessment");
            assertThat(properties.pairingPepperRef()).isEqualTo("env:ASSESSMENT_PAIRING_PEPPER");
            assertThat(properties.enabled()).isFalse();
            assertThat(properties.maxCodesPerAttempt()).isEqualTo(10);
            assertThat(properties.codeLimitWindow()).isEqualTo(Duration.ofHours(1));
            assertThat(properties.mock().enabled()).isFalse();
            assertThat(properties.mock().ineligibleAttempts()).isEmpty();
            assertThat(properties.mock().attemptDuration()).isEqualTo(Duration.ofHours(2));
        });
    }

    @Test
    void bindsConfiguredValues() {
        runner.withPropertyValues(
                        "app.assessment.pairing-code-ttl=PT1M",
                        "app.assessment.launch-scheme=demo-app",
                        "app.assessment.enabled=true",
                        "app.assessment.mock.enabled=true",
                        "app.assessment.mock.ineligible-attempts=a-1,a-2")
                .run(context -> {
                    AssessmentProperties properties = context.getBean(AssessmentProperties.class);

                    assertThat(properties.pairingCodeTtl()).isEqualTo(Duration.ofMinutes(1));
                    assertThat(properties.launchScheme()).isEqualTo("demo-app");
                    assertThat(properties.enabled()).isTrue();
                    assertThat(properties.mock().enabled()).isTrue();
                    assertThat(properties.mock().ineligibleAttempts()).containsExactlyInAnyOrder("a-1", "a-2");
                });
    }

    @Test
    void refusesToStartWithANonPositiveTtl() {
        runner.withPropertyValues("app.assessment.pairing-code-ttl=PT0S")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void rejectsInvalidValuesInTheConstructor() {
        Set<String> none = Set.of();
        AssessmentProperties.Mock mock = new AssessmentProperties.Mock(true, none, Duration.ofHours(1));
        AssessmentProperties.Session session = SessionPropertiesFixture.defaults();

        assertThatThrownBy(() -> new AssessmentProperties(Duration.ofMinutes(5), " ", "env:X", 1,
                Duration.ofHours(1), mock, session)).hasMessageContaining("launch-scheme");
        assertThatThrownBy(() -> new AssessmentProperties(Duration.ofMinutes(5), "s", null, 1,
                Duration.ofHours(1), mock, session)).hasMessageContaining("pairing-pepper-ref");
        assertThatThrownBy(() -> new AssessmentProperties(Duration.ofMinutes(5), "s", "env:X", 0,
                Duration.ofHours(1), mock, session)).hasMessageContaining("max-codes-per-attempt");
        assertThatThrownBy(() -> new AssessmentProperties(Duration.ofMinutes(5), "s", "env:X", 1,
                Duration.ofSeconds(-1), mock, session)).hasMessageContaining("code-limit-window");
        assertThatThrownBy(() -> new AssessmentProperties.Mock(true, none, null))
                .hasMessageContaining("attempt-duration");
    }

    @Test
    void providesASystemClockUnlessOneIsAlreadyDefined() {
        runner.withUserConfiguration(AssessmentConfiguration.class)
                .run(context -> assertThat(context).hasSingleBean(Clock.class));
    }

    @Test
    void bindsTheSessionDefaults() {
        runner.run(context -> {
            AssessmentProperties.Session session = context.getBean(AssessmentProperties.class).session();

            assertThat(session.tokenTtl()).isEqualTo(Duration.ofMinutes(30));
            assertThat(session.flushGrace()).isEqualTo(Duration.ofMinutes(10));
            assertThat(session.heartbeatIntervalSec()).isEqualTo(20);
            assertThat(session.refreshMaxSkew()).isEqualTo(Duration.ofMinutes(2));
            assertThat(session.supportedContractMajors()).containsExactly(1);
            assertThat(session.rateLimit().maxRequests()).isEqualTo(30);
            assertThat(session.rateLimit().window()).isEqualTo(Duration.ofMinutes(1));
            assertThat(session.rateLimit().sourceIpHeader()).isEqualTo("X-Forwarded-For");
        });
    }

    @Test
    void bindsConfiguredSessionValues() {
        runner.withPropertyValues("app.assessment.session.token-ttl=PT10M",
                        "app.assessment.session.supported-contract-majors=1,2",
                        "app.assessment.session.rate-limit.max-requests=3")
                .run(context -> {
                    AssessmentProperties.Session session = context.getBean(AssessmentProperties.class).session();

                    assertThat(session.tokenTtl()).isEqualTo(Duration.ofMinutes(10));
                    assertThat(session.supportedContractMajors()).containsExactlyInAnyOrder(1, 2);
                    assertThat(session.rateLimit().maxRequests()).isEqualTo(3);
                });
    }

    @Test
    void rejectsInvalidSessionValues() {
        AssessmentProperties.RateLimit limit = new AssessmentProperties.RateLimit(10, Duration.ofMinutes(1), "X");
        Set<Integer> majors = Set.of(1);

        assertThatThrownBy(() -> new AssessmentProperties.Session(Duration.ZERO, Duration.ofMinutes(10), 20,
                Duration.ofMinutes(2), majors, limit)).hasMessageContaining("token-ttl");
        assertThatThrownBy(() -> new AssessmentProperties.Session(Duration.ofMinutes(30), Duration.ofMinutes(10), 10,
                Duration.ofMinutes(2), majors, limit))
                .hasMessageContaining("heartbeat-interval-sec");
        assertThatThrownBy(() -> new AssessmentProperties.Session(Duration.ofMinutes(30), Duration.ofMinutes(10), 31,
                Duration.ofMinutes(2), majors, limit))
                .hasMessageContaining("heartbeat-interval-sec");
        assertThatThrownBy(() -> new AssessmentProperties.Session(Duration.ofMinutes(30), Duration.ofMinutes(10), 20,
                Duration.ofMinutes(2), Set.of(), limit))
                .hasMessageContaining("supported-contract-majors");
        assertThatThrownBy(() -> new AssessmentProperties.RateLimit(0, Duration.ofMinutes(1), "X"))
                .hasMessageContaining("max-requests");
        assertThatThrownBy(() -> new AssessmentProperties.RateLimit(1, Duration.ZERO, "X"))
                .hasMessageContaining("window");
        assertThatThrownBy(() -> new AssessmentProperties.RateLimit(1, Duration.ofMinutes(1), " "))
                .hasMessageContaining("source-ip-header");
    }
}
