package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.configs.GoalProperties;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalRepository;
import ar.edu.utn.frc.tup.p4.services.impl.GoalClosureServiceImpl;
import ar.edu.utn.frc.tup.p4.services.impl.GoalContributorsResourceSignal;
import ar.edu.utn.frc.tup.p4.services.impl.GoalForfeitChargeCounter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * Context startup validation tests for {@link GoalClosureServiceImpl} batch size
 * (US-9475 T01, US-9477 T03).
 */
@DisplayName("GoalClosureServiceImpl: context startup batch size validation")
class GoalClosureServiceContextTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(PropertyPlaceholderAutoConfiguration.class))
            .withUserConfiguration(GoalClosureServiceImpl.class, MockCollaboratorsConfig.class);

    @ParameterizedTest
    @ValueSource(ints = {0, -1, -50})
    @DisplayName("a batch size below 1 fails context startup")
    void contextStartup_shouldFail_whenBatchSizeIsBelowOne(int batchSize) {
        runner.withPropertyValues("market.goals.closure.batch-size=" + batchSize)
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .rootCause()
                            .isInstanceOf(IllegalStateException.class)
                            .hasMessageContaining("market.goals.closure.batch-size must be at least 1, got "
                                    + batchSize);
                });
    }

    @Test
    @DisplayName("a valid batch size starts up successfully")
    void contextStartup_shouldSucceed_whenBatchSizeIsValid() {
        runner.withPropertyValues("market.goals.closure.batch-size=10")
                .run(context -> assertThat(context).hasSingleBean(GoalClosureService.class));
    }

    @Configuration
    static class MockCollaboratorsConfig {

        @Bean
        GoalRepository goalRepository() {
            return mock(GoalRepository.class);
        }

        @Bean
        GoalContributionRepository goalContributionRepository() {
            return mock(GoalContributionRepository.class);
        }

        @Bean
        BankHoldClient bankHoldClient() {
            return mock(BankHoldClient.class);
        }

        @Bean
        GoalFailureNotificationTrigger goalFailureNotificationTrigger() {
            return mock(GoalFailureNotificationTrigger.class);
        }

        @Bean
        GoalForfeitChargeCounter goalForfeitChargeCounter() {
            return mock(GoalForfeitChargeCounter.class);
        }

        @Bean
        GoalContributorsResourceSignal goalContributorsResourceSignal() {
            return mock(GoalContributorsResourceSignal.class);
        }

        @Bean
        TransactionTemplate transactionTemplate() {
            return new TransactionTemplate(mock(PlatformTransactionManager.class));
        }

        @Bean
        Clock clock() {
            return Clock.systemUTC();
        }

        @Bean
        GoalProperties goalProperties() {
            return new GoalProperties();
        }
    }
}
