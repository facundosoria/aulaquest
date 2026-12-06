package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.ConfigurationPropertiesAutoConfiguration;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit test for {@link GoalProperties#getHoldTtlMargin()} and
 * {@link GoalProperties#getSettlementRetryAfter()} (US-9473 T03, US-9475 T05).
 */
class GoalPropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(GoalProperties.class)
            .withConfiguration(AutoConfigurations.of(
                    PropertyPlaceholderAutoConfiguration.class,
                    ConfigurationPropertiesAutoConfiguration.class));

    @Test
    @DisplayName("defaults: the hold TTL margin is one hour")
    void holdTtlMargin_shouldDefaultToOneHour() {
        assertThat(new GoalProperties().getHoldTtlMargin()).isEqualTo(Duration.ofHours(1));
        assertThat(GoalProperties.DEFAULT_HOLD_TTL_MARGIN).isEqualTo(Duration.ofHours(1));
    }

    @Test
    @DisplayName("defaults: the settlement retry after is five minutes")
    void settlementRetryAfter_shouldDefaultToFiveMinutes() {
        assertThat(new GoalProperties().getSettlementRetryAfter()).isEqualTo(Duration.ofMinutes(5));
        assertThat(GoalProperties.DEFAULT_SETTLEMENT_RETRY_AFTER).isEqualTo(Duration.ofMinutes(5));
    }

    @Test
    @DisplayName("defaults: the extension timeout is ten minutes")
    void extensionTimeout_shouldDefaultToTenMinutes() {
        assertThat(new GoalProperties().getExtensionTimeout()).isEqualTo(Duration.ofMinutes(10));
        assertThat(GoalProperties.DEFAULT_EXTENSION_TIMEOUT).isEqualTo(Duration.ofMinutes(10));
    }

    @Test
    @DisplayName("binding: application.properties maps MARKET_GOALS_HOLD_TTL_MARGIN with PT1H as fallback")
    void holdTtlMargin_shouldBeBoundFromEnvironmentVariable() {
        ApplicationContextRunner withConfigData = runner.withInitializer(new ConfigDataApplicationContextInitializer());

        withConfigData.run(context -> assertThat(context.getBean(GoalProperties.class).getHoldTtlMargin())
                .isEqualTo(Duration.ofHours(1)));
        withConfigData.withPropertyValues("MARKET_GOALS_HOLD_TTL_MARGIN=PT30M")
                .run(context -> assertThat(context.getBean(GoalProperties.class).getHoldTtlMargin())
                        .isEqualTo(Duration.ofMinutes(30)));
    }

    @Test
    @DisplayName("binding: application.properties maps MARKET_GOALS_SETTLEMENT_RETRY_AFTER with PT5M as fallback")
    void settlementRetryAfter_shouldBeBoundFromEnvironmentVariable() {
        ApplicationContextRunner withConfigData = runner.withInitializer(new ConfigDataApplicationContextInitializer());

        withConfigData.run(context -> assertThat(context.getBean(GoalProperties.class).getSettlementRetryAfter())
                .isEqualTo(Duration.ofMinutes(5)));
        withConfigData.withPropertyValues("MARKET_GOALS_SETTLEMENT_RETRY_AFTER=PT10M")
                .run(context -> assertThat(context.getBean(GoalProperties.class).getSettlementRetryAfter())
                        .isEqualTo(Duration.ofMinutes(10)));
    }

    @Test
    @DisplayName("binding: application.properties maps MARKET_GOALS_EXTENSION_TIMEOUT with PT10M as fallback")
    void extensionTimeout_shouldBeBoundFromEnvironmentVariable() {
        ApplicationContextRunner withConfigData = runner.withInitializer(new ConfigDataApplicationContextInitializer());

        withConfigData.run(context -> assertThat(context.getBean(GoalProperties.class).getExtensionTimeout())
                .isEqualTo(Duration.ofMinutes(10)));
        withConfigData.withPropertyValues("MARKET_GOALS_EXTENSION_TIMEOUT=PT15M")
                .run(context -> assertThat(context.getBean(GoalProperties.class).getExtensionTimeout())
                        .isEqualTo(Duration.ofMinutes(15)));
    }

    @Test
    @DisplayName("binding: market.goals.hold-ttl-margin overrides the default")
    void holdTtlMargin_shouldBeOverriddenByProperty() {
        runner.withPropertyValues("market.goals.hold-ttl-margin=PT6H")
                .run(context -> assertThat(context.getBean(GoalProperties.class).getHoldTtlMargin())
                        .isEqualTo(Duration.ofHours(6)));
    }

    @Test
    @DisplayName("binding: market.goals.settlement-retry-after overrides the default")
    void settlementRetryAfter_shouldBeOverriddenByProperty() {
        runner.withPropertyValues("market.goals.settlement-retry-after=PT2M")
                .run(context -> assertThat(context.getBean(GoalProperties.class).getSettlementRetryAfter())
                        .isEqualTo(Duration.ofMinutes(2)));
    }

    @Test
    @DisplayName("binding: market.goals.extension-timeout overrides the default")
    void extensionTimeout_shouldBeOverriddenByProperty() {
        runner.withPropertyValues("market.goals.extension-timeout=PT20M")
                .run(context -> assertThat(context.getBean(GoalProperties.class).getExtensionTimeout())
                        .isEqualTo(Duration.ofMinutes(20)));
    }

    @Test
    @DisplayName("validation: a negative margin fails the startup naming the property")
    void holdTtlMargin_shouldFailStartup_whenNegative() {
        runner.withPropertyValues("market.goals.hold-ttl-margin=-PT1M")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).rootCause().hasMessageContaining("holdTtlMargin");
                });
    }

    @Test
    @DisplayName("validation: a negative settlement retry after fails the startup naming the property")
    void settlementRetryAfter_shouldFailStartup_whenNegative() {
        runner.withPropertyValues("market.goals.settlement-retry-after=-PT1M")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).rootCause().hasMessageContaining("settlementRetryAfter");
                });
    }

    @Test
    @DisplayName("validation: a negative extension timeout fails the startup naming the property")
    void extensionTimeout_shouldFailStartup_whenNegative() {
        runner.withPropertyValues("market.goals.extension-timeout=-PT1M")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).rootCause().hasMessageContaining("extensionTimeout");
                });
    }

    @Test
    @DisplayName("binding: an empty margin keeps the one-hour default")
    void holdTtlMargin_shouldKeepDefault_whenEmpty() {
        runner.withPropertyValues("market.goals.hold-ttl-margin=")
                .run(context -> assertThat(context.getBean(GoalProperties.class).getHoldTtlMargin())
                        .isEqualTo(Duration.ofHours(1)));
    }

    @Test
    @DisplayName("binding: an empty settlement retry after keeps the five-minute default")
    void settlementRetryAfter_shouldKeepDefault_whenEmpty() {
        runner.withPropertyValues("market.goals.settlement-retry-after=")
                .run(context -> assertThat(context.getBean(GoalProperties.class).getSettlementRetryAfter())
                        .isEqualTo(Duration.ofMinutes(5)));
    }

    @Test
    @DisplayName("binding: an empty extension timeout keeps the ten-minute default")
    void extensionTimeout_shouldKeepDefault_whenEmpty() {
        runner.withPropertyValues("market.goals.extension-timeout=")
                .run(context -> assertThat(context.getBean(GoalProperties.class).getExtensionTimeout())
                        .isEqualTo(Duration.ofMinutes(10)));
    }

    @Test
    @DisplayName("defaults: the closure batch size is fifty")
    void closureBatchSize_shouldDefaultToFifty() {
        assertThat(new GoalProperties().getClosure().getBatchSize()).isEqualTo(50);
        assertThat(GoalProperties.Closure.DEFAULT_BATCH_SIZE).isEqualTo(50);
    }

    @Test
    @DisplayName("binding: market.goals.closure.batch-size overrides the default")
    void closureBatchSize_shouldBeOverriddenByProperty() {
        runner.withPropertyValues("market.goals.closure.batch-size=25")
                .run(context -> assertThat(context.getBean(GoalProperties.class).getClosure().getBatchSize())
                        .isEqualTo(25));
    }

    @Test
    @DisplayName("validation: a closure batch size of zero fails startup")
    void closureBatchSize_shouldFailStartup_whenZero() {
        runner.withPropertyValues("market.goals.closure.batch-size=0")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).rootCause().hasMessageContaining("closure.batchSize");
                });
    }

    @Test
    @DisplayName("defaults: the closing soon window is 24 hours")
    void closingSoonWindow_shouldDefaultTo24Hours() {
        assertThat(new GoalProperties().getClosingSoonWindow()).isEqualTo(Duration.ofHours(24));
        assertThat(GoalProperties.DEFAULT_CLOSING_SOON_WINDOW).isEqualTo(Duration.ofHours(24));
    }

    @Test
    @DisplayName("binding: application.properties maps MARKET_GOALS_CLOSING_SOON_WINDOW with PT24H as fallback")
    void closingSoonWindow_shouldBeBoundFromEnvironmentVariable() {
        ApplicationContextRunner withConfigData = runner.withInitializer(new ConfigDataApplicationContextInitializer());

        withConfigData.run(context -> assertThat(context.getBean(GoalProperties.class).getClosingSoonWindow())
                .isEqualTo(Duration.ofHours(24)));
        withConfigData.withPropertyValues("MARKET_GOALS_CLOSING_SOON_WINDOW=PT12H")
                .run(context -> assertThat(context.getBean(GoalProperties.class).getClosingSoonWindow())
                        .isEqualTo(Duration.ofHours(12)));
    }

    @Test
    @DisplayName("binding: market.goals.closing-soon-window overrides the default")
    void closingSoonWindow_shouldBeOverriddenByProperty() {
        runner.withPropertyValues("market.goals.closing-soon-window=PT48H")
                .run(context -> assertThat(context.getBean(GoalProperties.class).getClosingSoonWindow())
                        .isEqualTo(Duration.ofHours(48)));
    }

    @Test
    @DisplayName("validation: a negative closing soon window fails the startup")
    void closingSoonWindow_shouldFailStartup_whenNegative() {
        runner.withPropertyValues("market.goals.closing-soon-window=-PT1H")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).rootCause().hasMessageContaining("closingSoonWindow");
                });
    }

    @Test
    @DisplayName("item delivery deadline (US-9474 T04): PT1H and 50 by default, bound from the environment")
    void itemCreditTimeout_shouldDefaultToOneHourAndBeBoundFromEnvironmentVariable() {
        ApplicationContextRunner withConfigData = runner.withInitializer(new ConfigDataApplicationContextInitializer());

        withConfigData.run(context -> {
            GoalProperties properties = context.getBean(GoalProperties.class);
            assertThat(properties.getItemCreditTimeout()).isEqualTo(Duration.ofHours(1));
            assertThat(properties.getItemCreditCheckBatchSize()).isEqualTo(50);
        });
        withConfigData.withPropertyValues("MARKET_GOALS_ITEM_CREDIT_TIMEOUT=PT2H",
                        "MARKET_GOALS_ITEM_CREDIT_CHECK_BATCH_SIZE=10")
                .run(context -> {
                    GoalProperties properties = context.getBean(GoalProperties.class);
                    assertThat(properties.getItemCreditTimeout()).isEqualTo(Duration.ofHours(2));
                    assertThat(properties.getItemCreditCheckBatchSize()).isEqualTo(10);
                });
    }

    @Test
    @DisplayName("validation: a negative closure batch size fails startup")
    void closureBatchSize_shouldFailStartup_whenNegative() {
        runner.withPropertyValues("market.goals.closure.batch-size=-1")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).rootCause().hasMessageContaining("closure.batchSize");
                });
    }

    @Test
    @DisplayName("binding: an empty closing soon window keeps the 24-hour default")
    void closingSoonWindow_shouldKeepDefault_whenEmpty() {
        runner.withPropertyValues("market.goals.closing-soon-window=")
                .run(context -> assertThat(context.getBean(GoalProperties.class).getClosingSoonWindow())
                        .isEqualTo(Duration.ofHours(24)));
    }

    @Test
    @DisplayName("validation: a zero item delivery timeout or batch fails the startup naming the property")
    void itemCreditTimeout_shouldFailStartup_whenNotPositive() {
        runner.withPropertyValues("market.goals.item-credit-timeout=PT0S")
                .run(context -> assertThat(context.getStartupFailure()).rootCause()
                        .hasMessageContaining("itemCreditTimeout"));
        runner.withPropertyValues("market.goals.item-credit-check-batch-size=0")
                .run(context -> assertThat(context.getStartupFailure()).rootCause()
                        .hasMessageContaining("itemCreditCheckBatchSize"));
    }
}
