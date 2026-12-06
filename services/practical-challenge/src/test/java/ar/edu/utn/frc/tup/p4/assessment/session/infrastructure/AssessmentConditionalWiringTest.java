package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.application.AssessmentAccessTokenIssuerPort;
import ar.edu.utn.frc.tup.p4.assessment.session.application.AssessmentAccessTokenRevokerPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptClosePort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptDeadlinePort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.ChallengeEnvironmentPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.EnvironmentEligibilityPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.GitRemotePort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEventSink;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock.InMemorySessionEventSink;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock.MockAssessmentAccessTokenAdapter;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock.MockAttemptCloseAdapter;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock.MockAttemptDeadlineAdapter;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock.MockChallengeEnvironmentAdapter;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock.MockEligibilityAdapter;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock.MockGitRemoteAdapter;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock.MockStartupWarning;
import ar.edu.utn.frc.tup.p4.assessment.store.JdbcServerEventAppender;
import ar.edu.utn.frc.tup.p4.config.PersistedOrganizationLookup;
import ar.edu.utn.frc.tup.p4.config.ServiceClientProperties;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;
import ar.edu.utn.frc.tup.p4.repositories.AttemptTemplateBindingJpaRepository;
import ar.edu.utn.frc.tup.p4.support.MutableClock;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Focused tests for conditional Spring wiring of real adapters vs. mocks.
 */
class AssessmentConditionalWiringTest {

    private static final String PINNED_IMAGE =
            "maven@sha256:7c73e7304a117d6d3a2419d559f293929866a8c8d5d9d76887e02410aabad8a5";

    @Configuration
    @Import({
            AssessmentConfiguration.class,
            MockEligibilityAdapter.class,
            ConfiguredEligibilityAdapter.class,
            MockAttemptDeadlineAdapter.class,
            RecordedAttemptDeadlineAdapter.class,
            MockChallengeEnvironmentAdapter.class,
            ConfiguredChallengeEnvironmentAdapter.class,
            MockGitRemoteAdapter.class,
            ConfiguredGitRemoteAdapter.class,
            MockAssessmentAccessTokenAdapter.class,
            HttpUsersAssessmentAccessTokenAdapter.class,
            HttpUsersAssessmentAccessTokenRevoker.class,
            MockAttemptCloseAdapter.class,
            AttemptCloseAdapter.class,
            MockStartupWarning.class,
            InMemorySessionEventSink.class,
            JdbcSessionEventSink.class
    })
    static class TestAdapterConfiguration {

        @Bean
        @org.springframework.context.annotation.Primary
        Clock clock() {
            return new MutableClock(Instant.parse("2026-10-16T12:00:00Z"));
        }

        @Bean
        AttemptTemplateBindingJpaRepository attemptTemplateBindingJpaRepository() {
            return Mockito.mock(AttemptTemplateBindingJpaRepository.class, invocation -> Optional.empty());
        }

        @Bean("gatewayRestClient")
        RestClient gatewayRestClient() {
            return RestClient.builder().baseUrl("https://gateway.example.com").build();
        }

        @Bean
        ServiceTokenClient serviceTokenClient() {
            return Mockito.mock(ServiceTokenClient.class);
        }

        @Bean
        PersistedOrganizationLookup persistedOrganizationLookup() {
            return Mockito.mock(PersistedOrganizationLookup.class);
        }

        @Bean
        ServiceClientProperties serviceClientProperties() {
            return new ServiceClientProperties("https://gateway.example.com", "practical-challenge-service", "secret");
        }

        @Bean
        JdbcServerEventAppender jdbcServerEventAppender() {
            return Mockito.mock(JdbcServerEventAppender.class);
        }

        @Bean
        PlatformTransactionManager transactionManager() {
            return Mockito.mock(PlatformTransactionManager.class);
        }
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(ctx -> ctx.getBeanFactory().setConversionService(
                    org.springframework.boot.convert.ApplicationConversionService.getSharedInstance()))
            .withUserConfiguration(TestAdapterConfiguration.class)
            .withPropertyValues(
                    "app.gateway-url=https://gateway.example.com",
                    "app.api.private-path=/api/practical-challenge"
            );

    @Test
    void whenAssessmentMockEnabledIsFalse_andConfigured_thenWiresRealAdapters() {
        runner.withPropertyValues(
                "app.assessment.mock.enabled=false",
                "app.assessment.users.token-path=/api/users/auth/assessment-tokens",
                "app.assessment.users.connect-timeout=PT3S",
                "app.assessment.users.read-timeout=PT5S",
                "app.assessment.stack.toolchain-alias=maven",
                "app.assessment.stack.image=" + PINNED_IMAGE,
                "app.assessment.stack.workdir=/workspace",
                "app.assessment.stack.limits.cpus=2",
                "app.assessment.stack.limits.memory-mb=2048",
                "app.assessment.stack.limits.timeout-sec=600",
                "app.assessment.stack.limits.pids=512",
                "app.assessment.stack.network.egress=ALLOWLIST",
                "app.assessment.eligibility.mode=ATTEMPT_HAS_REPOSITORY"
        ).run(context -> {
            assertThat(context).hasNotFailed();

            // M1: Eligibility
            assertThat(context.getBeansOfType(EnvironmentEligibilityPort.class)).hasSize(1);
            assertThat(context.getBean(EnvironmentEligibilityPort.class))
                    .isInstanceOf(ConfiguredEligibilityAdapter.class);

            // M2: Deadline
            assertThat(context.getBean(AttemptDeadlinePort.class))
                    .isInstanceOf(RecordedAttemptDeadlineAdapter.class);
            assertThat(context.getBeansOfType(MockAttemptDeadlineAdapter.class)).isEmpty();

            // M3: Event sink (persistent JDBC)
            assertThat(context.getBean(SessionEventSink.class))
                    .isInstanceOf(JdbcSessionEventSink.class);
            assertThat(context.getBeansOfType(InMemorySessionEventSink.class)).isEmpty();

            // M4: Challenge environment / Stack
            assertThat(context.getBeansOfType(ChallengeEnvironmentPort.class)).hasSize(1);
            assertThat(context.getBean(ChallengeEnvironmentPort.class))
                    .isInstanceOf(ConfiguredChallengeEnvironmentAdapter.class);

            // M5: Git remote proxy
            assertThat(context.getBeansOfType(GitRemotePort.class)).hasSize(1);
            assertThat(context.getBean(GitRemotePort.class))
                    .isInstanceOf(ConfiguredGitRemoteAdapter.class);

            // M6: Token issuer & revoker
            assertThat(context.getBeansOfType(AssessmentAccessTokenIssuerPort.class)).hasSize(1);
            assertThat(context.getBean(AssessmentAccessTokenIssuerPort.class))
                    .isInstanceOf(HttpUsersAssessmentAccessTokenAdapter.class);
            assertThat(context.getBeansOfType(AssessmentAccessTokenRevokerPort.class)).hasSize(1);
            assertThat(context.getBean(AssessmentAccessTokenRevokerPort.class))
                    .isInstanceOf(HttpUsersAssessmentAccessTokenRevoker.class);

            // M8: Attempt close
            assertThat(context.getBeansOfType(AttemptClosePort.class)).hasSize(1);
            assertThat(context.getBean(AttemptClosePort.class))
                    .isInstanceOf(AttemptCloseAdapter.class);

            // Startup warning absent when mocks are disabled
            assertThat(context.getBeansOfType(MockStartupWarning.class)).isEmpty();

            // StackProperties binding check
            StackProperties stack = context.getBean(StackProperties.class);
            assertThat(stack.toolchainAlias()).isEqualTo("maven");
            assertThat(stack.image()).isEqualTo(PINNED_IMAGE);
            assertThat(stack.workdir()).isEqualTo("/workspace");
            assertThat(stack.limits().cpus()).isEqualTo(2);
            assertThat(stack.limits().memoryMb()).isEqualTo(2048);
            assertThat(stack.limits().timeoutSec()).isEqualTo(600);
            assertThat(stack.limits().pids()).isEqualTo(512);
            assertThat(stack.network().egress()).isEqualTo("ALLOWLIST");

        });
    }

    @Test
    void whenAssessmentMockEnabledIsTrue_thenPreservesMocksAndExcludesRealAdapters() {
        runner.withPropertyValues(
                "app.assessment.mock.enabled=true",
                "app.assessment.mock.in-memory-events=true"
        ).run(context -> {
            assertThat(context).hasNotFailed();

            // M1: Eligibility
            assertThat(context.getBeansOfType(EnvironmentEligibilityPort.class)).hasSize(1);
            assertThat(context.getBean(EnvironmentEligibilityPort.class))
                    .isInstanceOf(MockEligibilityAdapter.class);

            // M2: Deadline (Primary recorded adapter delegates to mock)
            assertThat(context.getBean(AttemptDeadlinePort.class))
                    .isInstanceOf(RecordedAttemptDeadlineAdapter.class);
            assertThat(context.getBeansOfType(MockAttemptDeadlineAdapter.class)).hasSize(1);

            // M3: Event sink (in-memory)
            assertThat(context.getBean(SessionEventSink.class))
                    .isInstanceOf(InMemorySessionEventSink.class);
            assertThat(context.getBeansOfType(JdbcSessionEventSink.class)).isEmpty();

            // M4: Challenge environment / Stack
            assertThat(context.getBeansOfType(ChallengeEnvironmentPort.class)).hasSize(1);
            assertThat(context.getBean(ChallengeEnvironmentPort.class))
                    .isInstanceOf(MockChallengeEnvironmentAdapter.class);

            // M5: Git remote proxy
            assertThat(context.getBeansOfType(GitRemotePort.class)).hasSize(1);
            assertThat(context.getBean(GitRemotePort.class))
                    .isInstanceOf(MockGitRemoteAdapter.class);

            // M6: Token issuer mock
            assertThat(context.getBeansOfType(AssessmentAccessTokenIssuerPort.class)).hasSize(1);
            assertThat(context.getBean(AssessmentAccessTokenIssuerPort.class))
                    .isInstanceOf(MockAssessmentAccessTokenAdapter.class);
            assertThat(context.getBeansOfType(AssessmentAccessTokenRevokerPort.class)).isEmpty();

            // M8: Attempt close mock
            assertThat(context.getBeansOfType(AttemptClosePort.class)).hasSize(1);
            assertThat(context.getBean(AttemptClosePort.class))
                    .isInstanceOf(MockAttemptCloseAdapter.class);

            // Startup warning is active
            assertThat(context.getBeansOfType(MockStartupWarning.class)).hasSize(1);

            // Real adapters are not registered
            assertThat(context.getBeansOfType(ConfiguredEligibilityAdapter.class)).isEmpty();
            assertThat(context.getBeansOfType(ConfiguredChallengeEnvironmentAdapter.class)).isEmpty();
            assertThat(context.getBeansOfType(ConfiguredGitRemoteAdapter.class)).isEmpty();
            assertThat(context.getBeansOfType(HttpUsersAssessmentAccessTokenAdapter.class)).isEmpty();
            assertThat(context.getBeansOfType(HttpUsersAssessmentAccessTokenRevoker.class)).isEmpty();
            assertThat(context.getBeansOfType(AttemptCloseAdapter.class)).isEmpty();
        });
    }

    @Test
    void whenAssessmentMockEnabledIsFalse_andInMemoryEventsFalse_thenJdbcSinkActive() {
        runner.withPropertyValues(
                "app.assessment.mock.enabled=false",
                "app.assessment.mock.in-memory-events=false"
        ).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(SessionEventSink.class)).isInstanceOf(JdbcSessionEventSink.class);
            assertThat(context.getBeansOfType(InMemorySessionEventSink.class)).isEmpty();
        });
    }

    @Test
    void whenAssessmentMockEnabledMissing_thenDefaultsToFailClosedRealAdapters() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            // Default configuration without explicit mock.enabled matches configured adapters
            assertThat(context.getBean(EnvironmentEligibilityPort.class))
                    .isInstanceOf(ConfiguredEligibilityAdapter.class);
            assertThat(context.getBean(ChallengeEnvironmentPort.class))
                    .isInstanceOf(ConfiguredChallengeEnvironmentAdapter.class);
            assertThat(context.getBean(GitRemotePort.class))
                    .isInstanceOf(ConfiguredGitRemoteAdapter.class);
            assertThat(context.getBean(AttemptClosePort.class))
                    .isInstanceOf(AttemptCloseAdapter.class);
            assertThat(context.getBeansOfType(MockStartupWarning.class)).isEmpty();
        });
    }
}
