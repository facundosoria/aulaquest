package ar.edu.utn.frc.tup.p4.config;

import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingRecoveryJob;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingRecoveryProperties;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.HttpLlmInferenceTransport;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.LlmInferenceTransportProperties;
import ar.edu.utn.frc.tup.p4.repositories.ExecutionJpaRepository;
import ar.edu.utn.frc.tup.p4.services.LlmGradingRecoveryService;
import ar.edu.utn.frc.tup.p4.services.RepositoryGradingRouteTrigger;
import ar.edu.utn.frc.tup.p4.services.RepositoryGradingRoutingJob;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.time.Clock;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/** Loads the shipped profile, not a copy of its settings, without starting any worker or HTTP call. */
class GradingProductionConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(HttpLlmInferenceTransport.class, GradingRecoveryJob.class,
                    RepositoryGradingRoutingJob.class)
            .withBean(Clock.class, Clock::systemUTC)
            .withBean(ar.edu.utn.frc.tup.p4.config.PersistedOrganizationLookup.class,
                    () -> mock(ar.edu.utn.frc.tup.p4.config.PersistedOrganizationLookup.class))
            .withBean(LlmGradingRecoveryService.class, () -> mock(LlmGradingRecoveryService.class))
            .withBean(ExecutionJpaRepository.class, () -> mock(ExecutionJpaRepository.class))
            .withBean(RepositoryGradingRouteTrigger.class, () -> mock(RepositoryGradingRouteTrigger.class));

    @Test
    void productionRegistersTransportAndBothWorkersUsingTheConfiguredGateway() {
        runner.withPropertyValues("spring.profiles.active=prod", "GATEWAY_URL=http://gateway.test:8080")
                .run(context -> {
                    assertThat(context).hasNotFailed().hasSingleBean(HttpLlmInferenceTransport.class)
                            .hasSingleBean(GradingRecoveryJob.class).hasSingleBean(RepositoryGradingRoutingJob.class);
                    var properties = context.getBean(LlmInferenceTransportProperties.class);
                    assertThat(properties.baseUrl()).isEqualTo("http://gateway.test:8080/api/llm");
                    assertThat(properties.readTimeout()).isEqualTo(Duration.ofSeconds(20));
                });
    }

    @Test
    void productionRetainsAnExplicitOperationalKillSwitchAndEndpointOverride() {
        runner.withPropertyValues("spring.profiles.active=prod", "GATEWAY_URL=http://gateway.test:8080",
                        "GRADING_RECOVERY_ENABLED=false", "GRADING_INFERENCE_BASE_URL=https://gateway.test/api/llm",
                        "GRADING_INFERENCE_READ_TIMEOUT=3s")
                .run(context -> {
                    assertThat(context).hasNotFailed().hasSingleBean(HttpLlmInferenceTransport.class)
                            .doesNotHaveBean(GradingRecoveryJob.class).doesNotHaveBean(RepositoryGradingRoutingJob.class);
                    assertThat(context.getBean(LlmInferenceTransportProperties.class).baseUrl())
                            .isEqualTo("https://gateway.test/api/llm");
                    assertThat(context.getBean(LlmInferenceTransportProperties.class).readTimeout())
                            .isEqualTo(Duration.ofSeconds(3));
                });
    }

    @Test
    void productionBindsTheGradingInferenceBoundsWithDefaultsAndOverrides() {
        var withProperties = runner.withUserConfiguration(GradingRecoveryConfiguration.class);
        withProperties.withPropertyValues("spring.profiles.active=prod", "GATEWAY_URL=http://gateway.test:8080")
                .run(context -> {
                    var limits = context.getBean(
                            ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceLimitsProperties.class);
                    assertThat(limits.timeoutMs()).isEqualTo(240000);
                    assertThat(limits.maxOutputTokens()).isEqualTo(8192);
                });
        withProperties.withPropertyValues("spring.profiles.active=prod", "GATEWAY_URL=http://gateway.test:8080",
                        "GRADING_INFERENCE_TIMEOUT_MS=60000", "GRADING_INFERENCE_MAX_OUTPUT_TOKENS=4096")
                .run(context -> {
                    var limits = context.getBean(
                            ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceLimitsProperties.class);
                    assertThat(limits.timeoutMs()).isEqualTo(60000);
                    assertThat(limits.maxOutputTokens()).isEqualTo(4096);
                });
    }

    @Test
    void productionBindsTheShortPollingOfAcceptedInferencesWithSafeDefaultsAndOverrides() {
        var withProperties = runner.withUserConfiguration(GradingRecoveryConfiguration.class);
        withProperties.withPropertyValues("spring.profiles.active=prod", "GATEWAY_URL=http://gateway.test:8080")
                .run(context -> {
                    var properties = context.getBean(GradingRecoveryProperties.class);
                    assertThat(properties.pollDelay()).isEqualTo(Duration.ofSeconds(15));
                    assertThat(properties.pollMaxDelay()).isEqualTo(Duration.ofSeconds(60));
                    assertThat(properties.pollWindow()).isEqualTo(Duration.ofMinutes(10));
                    assertThat(properties.reconcileDelay()).isEqualTo(Duration.ofMinutes(15));
                    assertThat(properties.retryDelay()).isEqualTo(Duration.ofMinutes(2));
                });
        withProperties.withPropertyValues("spring.profiles.active=prod", "GATEWAY_URL=http://gateway.test:8080",
                        "GRADING_RECOVERY_POLL_DELAY=5s", "GRADING_RECOVERY_POLL_MAX_DELAY=20s",
                        "GRADING_RECOVERY_POLL_WINDOW=2m")
                .run(context -> {
                    var properties = context.getBean(GradingRecoveryProperties.class);
                    assertThat(properties.pollDelay()).isEqualTo(Duration.ofSeconds(5));
                    assertThat(properties.pollMaxDelay()).isEqualTo(Duration.ofSeconds(20));
                    assertThat(properties.pollWindow()).isEqualTo(Duration.ofMinutes(2));
                });
        withProperties.withPropertyValues("spring.profiles.active=prod", "GATEWAY_URL=http://gateway.test:8080",
                        "GRADING_RECOVERY_POLL_DELAY=0s")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void developmentDoesNotStartModelCallsImplicitly() {
        runner.withPropertyValues("spring.profiles.active=dev").run(context ->
                assertThat(context).hasNotFailed().doesNotHaveBean(HttpLlmInferenceTransport.class)
                        .doesNotHaveBean(GradingRecoveryJob.class).doesNotHaveBean(RepositoryGradingRoutingJob.class));
    }

    @Test
    void productionRejectsAnInvalidTransportTimeoutAtBinding() {
        runner.withPropertyValues("spring.profiles.active=prod", "GATEWAY_URL=http://gateway.test:8080",
                        "GRADING_INFERENCE_READ_TIMEOUT=0s")
                .run(context -> assertThat(context).hasFailed());
    }
}
