package ar.edu.utn.frc.tup.p4.administration.services.audit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Tests of the typed audit settings (06B-T4): binding of app.audit.topic and its fallback.
 */
@Tag("unit")
class AuditPropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(EnableAuditProperties.class);

    @Test
    @DisplayName("Without app.audit.topic the topic ratified with T01 is used")
    void bind_topicMissing_usesDefaultTopic() {
        // GIVEN / WHEN
        runner.run(context -> {
            // THEN
            assertThat(context.getBean(AuditProperties.class).resolvedTopic())
                    .isEqualTo(AuditProperties.DEFAULT_TOPIC);
        });
    }

    @Test
    @DisplayName("app.audit.topic is bound from the configuration")
    void bind_topicConfigured_usesIt() {
        // GIVEN
        ApplicationContextRunner configured = runner.withPropertyValues("app.audit.topic=identity.audit.events.v2");

        // WHEN
        configured.run(context -> {
            // THEN
            assertThat(context.getBean(AuditProperties.class).resolvedTopic())
                    .isEqualTo("identity.audit.events.v2");
        });
    }

    @ParameterizedTest(name = "topic \"{0}\" falls back to the default")
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    @DisplayName("A blank topic never reaches the outbox, which would send it to administration.events")
    void resolvedTopic_blank_returnsDefault(String topic) {
        // GIVEN
        AuditProperties properties = new AuditProperties();
        properties.setTopic(topic);

        // WHEN
        String resolved = properties.resolvedTopic();

        // THEN
        assertEquals(AuditProperties.DEFAULT_TOPIC, resolved);
    }

    @Test
    @DisplayName("A configured topic is trimmed")
    void resolvedTopic_withSpaces_isTrimmed() {
        // GIVEN
        AuditProperties properties = new AuditProperties();
        properties.setTopic("  identity.audit.events  ");

        // WHEN / THEN
        assertEquals("identity.audit.events", properties.resolvedTopic());
    }

    @ParameterizedTest(name = "topic \"{0}\" fails the startup")
    @ValueSource(strings = {"identity audit events", "identity.audit#events", "auditoría"})
    @DisplayName("A non-blank topic that Kafka would reject fails the startup naming the property")
    void bind_invalidTopic_failsStartup(String invalid) {
        // GIVEN
        ApplicationContextRunner configured = runner.withPropertyValues("app.audit.topic=" + invalid);

        // WHEN
        configured.run(context -> {
            // THEN
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasStackTraceContaining("app.audit.topic");
        });
    }

    @Test
    @DisplayName("A topic longer than Kafka's 249 characters fails the startup")
    void bind_topicTooLong_failsStartup() {
        // GIVEN
        ApplicationContextRunner configured = runner.withPropertyValues("app.audit.topic=" + "a".repeat(250));

        // WHEN
        configured.run(context -> {
            // THEN
            assertThat(context).hasFailed();
        });
    }

    @Test
    @DisplayName("A topic of exactly 249 characters is accepted")
    void bind_topicAtMaxLength_isAccepted() {
        // GIVEN
        String longest = "a".repeat(249);
        ApplicationContextRunner configured = runner.withPropertyValues("app.audit.topic=" + longest);

        // WHEN
        configured.run(context -> {
            // THEN
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(AuditProperties.class).resolvedTopic()).isEqualTo(longest);
        });
    }

    /** Registers only the audit settings in the test context. */
    @EnableConfigurationProperties(AuditProperties.class)
    static class EnableAuditProperties {
    }
}
