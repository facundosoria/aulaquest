package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.ConfigurationPropertiesAutoConfiguration;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.support.ResourcePropertySource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit test for {@link MessagingProperties} (US-138 T07, design KD1):
 * {@code transport} defaults to {@code mock}, and a
 * {@code @ConditionalOnProperty(havingValue = "mock", matchIfMissing = true)}
 * bean is present with no property set and absent under {@code kafka},
 * mirroring {@link LoopbackExecutorConfig}'s actual wiring.
 */
class MessagingPropertiesTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(MockOnlyBeanConfig.class);

    private final ApplicationContextRunner applicationPropertiesRunner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(MessagingProperties.class)
            .withConfiguration(AutoConfigurations.of(
                    PropertyPlaceholderAutoConfiguration.class,
                    ConfigurationPropertiesAutoConfiguration.class));

    @Test
    @DisplayName("defaults: transport, relay, loopback and topics carry documented defaults")
    void defaults_shouldBeMockTransport() {
        MessagingProperties properties = new MessagingProperties();

        assertThat(properties.getTransport()).isEqualTo("mock");
        assertThat(properties.getProducer()).isEqualTo("market-service");
        assertThat(properties.getLoopback().getPoolSize()).isEqualTo(4);
        assertThat(properties.getAccountingHoldsConcurrency()).isEqualTo(3);
        assertThat(properties.getRelay().getBatchSize()).isPositive();
        assertThat(properties.getRelay().getIntervalMs()).isPositive();
        assertThat(properties.getTopics().getAccountingHoldsCommands()).isEqualTo("accounting.events");
        assertThat(properties.getTopics().getAccountingHoldsEvents()).isEqualTo("accounting.events");
        assertThat(properties.getTopics().getOrderEvents()).isEqualTo("market.events");
        assertThat(properties.getTopics().getMarketEvents()).isEqualTo("market.events");
        assertThat(properties.getTopics().getCoursesEvents()).isEqualTo("courses.events");
    }

    @Test
    @DisplayName("binding: topic properties can be overridden by environment properties")
    void topics_shouldBeOverriddenByProperties() {
        new ApplicationContextRunner()
                .withUserConfiguration(MessagingProperties.class)
                .withConfiguration(AutoConfigurations.of(
                        PropertyPlaceholderAutoConfiguration.class,
                        ConfigurationPropertiesAutoConfiguration.class))
                .withPropertyValues(
                        "market.messaging.topics.accounting-holds-commands=custom.accounting.commands",
                        "market.messaging.topics.accounting-holds-events=custom.accounting.events",
                        "market.messaging.topics.order-events=custom.order.events",
                        "market.messaging.topics.courses-events=custom.courses.events")
                .run(context -> {
                    assertThat(context).hasSingleBean(MessagingProperties.class);
                    MessagingProperties props = context.getBean(MessagingProperties.class);
                    assertThat(props.getTopics().getAccountingHoldsCommands())
                            .isEqualTo("custom.accounting.commands");
                    assertThat(props.getTopics().getAccountingHoldsEvents())
                            .isEqualTo("custom.accounting.events");
                    assertThat(props.getTopics().getOrderEvents())
                            .isEqualTo("custom.order.events");
                    assertThat(props.getTopics().getCoursesEvents())
                            .isEqualTo("custom.courses.events");
                });
    }

    @Test
    @DisplayName("binding: producer property can be overridden by environment properties")
    void producer_shouldBeOverriddenByProperties() {
        new ApplicationContextRunner()
                .withUserConfiguration(MessagingProperties.class)
                .withConfiguration(AutoConfigurations.of(
                        PropertyPlaceholderAutoConfiguration.class,
                        ConfigurationPropertiesAutoConfiguration.class))
                .withPropertyValues("market.messaging.producer=custom-producer")
                .run(context -> {
                    assertThat(context).hasSingleBean(MessagingProperties.class);
                    MessagingProperties props = context.getBean(MessagingProperties.class);
                    assertThat(props.getProducer()).isEqualTo("custom-producer");
                });
    }

    @Test
    @DisplayName("binding: accounting-holds-concurrency can be overridden by environment properties")
    void accountingHoldsConcurrency_shouldBeOverriddenByProperties() {
        new ApplicationContextRunner()
                .withUserConfiguration(MessagingProperties.class)
                .withConfiguration(AutoConfigurations.of(
                        PropertyPlaceholderAutoConfiguration.class,
                        ConfigurationPropertiesAutoConfiguration.class))
                .withPropertyValues("market.messaging.accounting-holds-concurrency=5")
                .run(context -> {
                    assertThat(context).hasSingleBean(MessagingProperties.class);
                    MessagingProperties props = context.getBean(MessagingProperties.class);
                    assertThat(props.getAccountingHoldsConcurrency()).isEqualTo(5);
                });
    }

    @Test
    @DisplayName("fallback: orderEvents defaults to marketEvents when not explicitly set")
    void orderEvents_shouldDefaultToMarketEvents() {
        MessagingProperties.Topics topics = new MessagingProperties.Topics();
        topics.setMarketEvents("custom.market.events");
        assertThat(topics.getOrderEvents()).isEqualTo("custom.market.events");
    }

    @Test
    @DisplayName("application.properties defaults: topics match application.properties configuration")
    void applicationProperties_shouldProvideDefaults() {
        applicationPropertiesRunner.run(context -> {
            MessagingProperties props = context.getBean(MessagingProperties.class);
            assertThat(props.getProducer()).isEqualTo("market-service");
            assertThat(props.getAccountingHoldsConcurrency()).isEqualTo(3);
            assertThat(props.getTopics().getAccountingHoldsCommands()).isEqualTo("accounting.events");
            assertThat(props.getTopics().getAccountingHoldsEvents()).isEqualTo("accounting.events");
            assertThat(props.getTopics().getMarketEvents()).isEqualTo("market.events");
            assertThat(props.getTopics().getOrderEvents()).isEqualTo("market.events");
            assertThat(props.getTopics().getCoursesEvents()).isEqualTo("courses.events");
        });
    }

    @Test
    @DisplayName("application.properties inheritance: order-events inherits overridden market-events")
    void applicationProperties_orderEvents_shouldInheritOverriddenMarketEvents() {
        applicationPropertiesRunner
                .withPropertyValues("MARKET_MESSAGING_TOPIC_MARKET_EVENTS=custom.shared.events")
                .run(context -> {
                    MessagingProperties props = context.getBean(MessagingProperties.class);
                    assertThat(props.getTopics().getMarketEvents()).isEqualTo("custom.shared.events");
                    assertThat(props.getTopics().getOrderEvents()).isEqualTo("custom.shared.events");
                });
    }

    @Test
    @DisplayName("application.properties override: environment variables override each topic independently")
    void applicationProperties_topics_shouldBeOverriddenByEnvironmentVariables() {
        applicationPropertiesRunner
                .withPropertyValues(
                        "MARKET_MESSAGING_TOPIC_ACCOUNTING_HOLDS_COMMANDS=custom.accounting.commands",
                        "MARKET_MESSAGING_TOPIC_ACCOUNTING_HOLDS_EVENTS=custom.accounting.events",
                        "MARKET_MESSAGING_TOPIC_MARKET_EVENTS=custom.market.events",
                        "MARKET_MESSAGING_TOPIC_ORDER_EVENTS=custom.order.events",
                        "MARKET_MESSAGING_TOPIC_COURSES_EVENTS=custom.courses.events")
                .run(context -> {
                    MessagingProperties props = context.getBean(MessagingProperties.class);
                    assertThat(props.getTopics().getAccountingHoldsCommands())
                            .isEqualTo("custom.accounting.commands");
                    assertThat(props.getTopics().getAccountingHoldsEvents())
                            .isEqualTo("custom.accounting.events");
                    assertThat(props.getTopics().getMarketEvents())
                            .isEqualTo("custom.market.events");
                    assertThat(props.getTopics().getOrderEvents())
                            .isEqualTo("custom.order.events");
                    assertThat(props.getTopics().getCoursesEvents())
                            .isEqualTo("custom.courses.events");
                });
    }

    @Test
    @DisplayName("US-5219 T06 defaults: relay retries ten times, waiting 2 s doubled up to 5 min")
    void defaults_shouldCarryRelayRetrySettings() {
        MessagingProperties.Relay relay = new MessagingProperties().getRelay();

        assertThat(relay.getMaxAttempts()).isEqualTo(10);
        assertThat(relay.getBackoffBaseMs()).isEqualTo(2000L);
        assertThat(relay.getBackoffMaxMs()).isEqualTo(300_000L);
    }

    @Test
    @DisplayName("the accounting.events backoff is ON with 1 s x2, 16 s, 120 s by default")
    void accountingEventsRetry_shouldCarryDocumentedDefaults() {
        MessagingProperties.AccountingEventsRetry retry = new MessagingProperties().getAccountingEventsRetry();

        assertThat(retry.isEnabled()).isTrue();
        assertThat(retry.getInitialInterval()).isEqualTo(Duration.ofSeconds(1));
        assertThat(retry.getMultiplier()).isEqualTo(2.0);
        assertThat(retry.getMaxInterval()).isEqualTo(Duration.ofSeconds(16));
        assertThat(retry.getMaxElapsed()).isEqualTo(Duration.ofSeconds(120));
    }

    @Test
    @DisplayName("main application.properties defaults and environment overrides")
    void accountingEventsRetry_shouldBindFromTheMainApplicationProperties() {
        mainApplicationPropertiesRunner().run(context -> {
            MessagingProperties.AccountingEventsRetry retry = context.getBean(MessagingProperties.class)
                    .getAccountingEventsRetry();
            assertThat(retry.isEnabled()).isTrue();
            assertThat(retry.getInitialInterval()).isEqualTo(Duration.ofSeconds(1));
            assertThat(retry.getMultiplier()).isEqualTo(2.0);
            assertThat(retry.getMaxInterval()).isEqualTo(Duration.ofSeconds(16));
            assertThat(retry.getMaxElapsed()).isEqualTo(Duration.ofSeconds(120));
        });
        mainApplicationPropertiesRunner().withPropertyValues(
                "MARKET_MESSAGING_ACCOUNTING_EVENTS_RETRY_ENABLED=false",
                "MARKET_MESSAGING_ACCOUNTING_EVENTS_RETRY_INITIAL_INTERVAL=2s",
                "MARKET_MESSAGING_ACCOUNTING_EVENTS_RETRY_MULTIPLIER=3.0",
                "MARKET_MESSAGING_ACCOUNTING_EVENTS_RETRY_MAX_INTERVAL=30s",
                "MARKET_MESSAGING_ACCOUNTING_EVENTS_RETRY_MAX_ELAPSED=3m").run(context -> {
                    MessagingProperties.AccountingEventsRetry retry = context.getBean(MessagingProperties.class)
                            .getAccountingEventsRetry();
                    assertThat(retry.isEnabled()).isFalse();
                    assertThat(retry.getInitialInterval()).isEqualTo(Duration.ofSeconds(2));
                    assertThat(retry.getMultiplier()).isEqualTo(3.0);
                    assertThat(retry.getMaxInterval()).isEqualTo(Duration.ofSeconds(30));
                    assertThat(retry.getMaxElapsed()).isEqualTo(Duration.ofMinutes(3));
                });
    }

    @ParameterizedTest
    @CsvSource({
        "market.messaging.accounting-events-retry.initial-interval, 0s",
        "market.messaging.accounting-events-retry.multiplier, 0.5",
        "market.messaging.accounting-events-retry.max-interval, 0s",
        "market.messaging.accounting-events-retry.max-interval, 61s",
        "market.messaging.accounting-events-retry.max-elapsed, 0s",
        "market.messaging.accounting-events-retry.max-elapsed, 301s",
        "market.messaging.accounting-events-retry.initial-interval, 17s"})
    @DisplayName("validation: a non-positive or out-of-bound value stops the startup")
    void accountingEventsRetry_shouldStopStartup_whenOutOfBounds(String property, String value) {
        new ApplicationContextRunner()
                .withUserConfiguration(MessagingProperties.class)
                .withConfiguration(AutoConfigurations.of(
                        PropertyPlaceholderAutoConfiguration.class,
                        ConfigurationPropertiesAutoConfiguration.class))
                .withPropertyValues(property + "=" + value)
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).hasStackTraceContaining("accountingEventsRetry");
                });
    }

    @Test
    @DisplayName("validation: the documented upper bounds (60 s, 5 min) are accepted")
    void accountingEventsRetry_shouldStartContext_atTheUpperBounds() {
        new ApplicationContextRunner()
                .withUserConfiguration(MessagingProperties.class)
                .withConfiguration(AutoConfigurations.of(
                        PropertyPlaceholderAutoConfiguration.class,
                        ConfigurationPropertiesAutoConfiguration.class))
                .withPropertyValues(
                        "market.messaging.accounting-events-retry.initial-interval=60s",
                        "market.messaging.accounting-events-retry.max-interval=60s",
                        "market.messaging.accounting-events-retry.max-elapsed=5m")
                .run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    @DisplayName("US-5219 T06 main application.properties: relay retry settings take the documented defaults")
    void mainApplicationProperties_shouldProvideRelayRetryDefaults() {
        mainApplicationPropertiesRunner().run(context -> {
            MessagingProperties.Relay relay = context.getBean(MessagingProperties.class).getRelay();
            assertThat(relay.getMaxAttempts()).isEqualTo(10);
            assertThat(relay.getBackoffBaseMs()).isEqualTo(2000L);
            assertThat(relay.getBackoffMaxMs()).isEqualTo(300_000L);
        });
    }

    @Test
    @DisplayName("US-5219 T06 main application.properties: environment variables override the relay retry settings")
    void mainApplicationProperties_relayRetry_shouldBeOverriddenByEnvironmentVariables() {
        mainApplicationPropertiesRunner()
                .withPropertyValues(
                        "MARKET_MESSAGING_RELAY_MAX_ATTEMPTS=3",
                        "MARKET_MESSAGING_RELAY_BACKOFF_BASE_MS=500",
                        "MARKET_MESSAGING_RELAY_BACKOFF_MAX_MS=60000")
                .run(context -> {
                    MessagingProperties.Relay relay = context.getBean(MessagingProperties.class).getRelay();
                    assertThat(relay.getMaxAttempts()).isEqualTo(3);
                    assertThat(relay.getBackoffBaseMs()).isEqualTo(500L);
                    assertThat(relay.getBackoffMaxMs()).isEqualTo(60_000L);
                });
    }

    /**
     * Runner over the real {@code src/main/resources/application.properties}:
     * the test profile replaces that file, so it is read from disk, as
     * {@code SpringDocPropertiesTest} does.
     */
    private ApplicationContextRunner mainApplicationPropertiesRunner() {
        return new ApplicationContextRunner()
                .withInitializer(context -> {
                    try {
                        context.getEnvironment().getPropertySources().addLast(
                                new ResourcePropertySource("file:src/main/resources/application.properties"));
                    } catch (IOException ex) {
                        throw new UncheckedIOException(ex);
                    }
                })
                .withUserConfiguration(MessagingProperties.class)
                .withConfiguration(org.springframework.boot.autoconfigure.AutoConfigurations.of(
                        org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration.class,
                        org.springframework.boot.autoconfigure.context.ConfigurationPropertiesAutoConfiguration.class));
    }

    @ParameterizedTest
    @CsvSource({
        "market.messaging.relay.max-attempts, relay.maxAttempts",
        "market.messaging.relay.backoff-base-ms, relay.backoffBaseMs",
        "market.messaging.relay.backoff-max-ms, relay.backoffMaxMs"})
    @DisplayName("US-5219 T06 validation: a relay retry setting below 1 stops the startup naming the field")
    void relayRetrySettings_shouldStopStartup_whenBelowOne(String property, String field) {
        new ApplicationContextRunner()
                .withUserConfiguration(MessagingProperties.class)
                .withConfiguration(AutoConfigurations.of(
                        PropertyPlaceholderAutoConfiguration.class,
                        ConfigurationPropertiesAutoConfiguration.class))
                .withPropertyValues(property + "=0")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).hasStackTraceContaining(field);
                });
    }

    @Test
    @DisplayName("US-5219 T06 validation: valid relay retry settings start the context")
    void relayRetrySettings_shouldStartContext_whenPositive() {
        new ApplicationContextRunner()
                .withUserConfiguration(MessagingProperties.class)
                .withConfiguration(AutoConfigurations.of(
                        PropertyPlaceholderAutoConfiguration.class,
                        ConfigurationPropertiesAutoConfiguration.class))
                .withPropertyValues(
                        "market.messaging.relay.max-attempts=1",
                        "market.messaging.relay.backoff-base-ms=1",
                        "market.messaging.relay.backoff-max-ms=1")
                .run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    @DisplayName("havingValue wiring: a mock-only bean is present with no transport property set")
    void mockOnlyBean_shouldBePresent_whenTransportPropertyMissing() {
        contextRunner.run(context -> assertThat(context).hasSingleBean(String.class));
    }

    @Test
    @DisplayName("havingValue wiring: a mock-only bean is absent under transport=kafka")
    void mockOnlyBean_shouldBeAbsent_whenTransportIsKafka() {
        contextRunner.withPropertyValues("market.messaging.transport=kafka")
                .run(context -> assertThat(context).doesNotHaveBean(String.class));
    }

    /**
     * Minimal stand-in mirroring {@link LoopbackExecutorConfig}'s exact
     * {@code @ConditionalOnProperty} wiring, without pulling in the real
     * executor's lifecycle.
     */
    @Configuration
    static class MockOnlyBeanConfig {

        /**
         * Mirrors the mock-only conditional wiring with a trivial bean type.
         *
         * @return a marker bean, present only under the {@code mock} transport
         */
        @org.springframework.context.annotation.Bean
        @org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(
                name = "market.messaging.transport", havingValue = "mock", matchIfMissing = true)
        String mockOnlyMarkerBean() {
            return "mock-only";
        }
    }
}
