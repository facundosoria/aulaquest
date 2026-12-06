package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptClosePort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptDeadlinePort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.EnvironmentEligibilityPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.GitRemotePort;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock.MockAttemptCloseAdapter;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock.MockAttemptDeadlineAdapter;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock.MockEligibilityAdapter;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock.MockGitRemoteAdapter;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptTemplateBindingJpaRepository;
import ar.edu.utn.frc.tup.p4.support.MutableClock;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.mockito.Mockito;

import java.util.Optional;

import java.time.Clock;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class UnavailableAdaptersTest {

    private static final AttemptEntity ATTEMPT = AttemptEntity.builder().id("a-1")
            .creationDatetime(Instant.parse("2026-10-03T10:00:00Z")).studentId("student").build();

    @Configuration
    @EnableConfigurationProperties(AssessmentProperties.class)
    @Import({MockEligibilityAdapter.class, MockAttemptDeadlineAdapter.class, ConfiguredEligibilityAdapter.class,
            RecordedAttemptDeadlineAdapter.class, MockAttemptCloseAdapter.class, AttemptCloseAdapter.class,
            MockGitRemoteAdapter.class, ConfiguredGitRemoteAdapter.class})
    static class Adapters {

        @Bean
        Clock clock() {
            return new MutableClock(Instant.parse("2026-10-03T12:00:00Z"));
        }

        @Bean
        AttemptTemplateBindingJpaRepository attemptTemplateBindingJpaRepository() {
            return Mockito.mock(AttemptTemplateBindingJpaRepository.class, invocation -> Optional.empty());
        }
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Adapters.class)
            .withPropertyValues("app.gateway-url=https://gateway.example", "app.api.private-path=/api");

    @Test
    void withoutADeadlineTheAttemptIsUnlimited() {
        runner.run(context -> assertThat(context.getBean(AttemptDeadlinePort.class).deadlineOf(ATTEMPT)).isEmpty());
    }

    @Test
    void theMocksAreOffByDefaultAndTheUnavailableAdaptersStandIn() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBeansOfType(EnvironmentEligibilityPort.class)).hasSize(1);
            assertThat(context.getBean(EnvironmentEligibilityPort.class))
                    .isInstanceOf(ConfiguredEligibilityAdapter.class);
            assertThat(context.getBean(AttemptDeadlinePort.class))
                    .isInstanceOf(RecordedAttemptDeadlineAdapter.class);
            assertThat(context.getBean(AttemptClosePort.class)).isInstanceOf(AttemptCloseAdapter.class);
            assertThat(context.getBeansOfType(GitRemotePort.class)).hasSize(1);
            assertThat(context.getBean(GitRemotePort.class)).isInstanceOf(ConfiguredGitRemoteAdapter.class);
        });
    }

    @Test
    void enablingTheMocksSwapsTheAdapters() {
        runner.withPropertyValues("app.assessment.mock.enabled=true").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBeansOfType(EnvironmentEligibilityPort.class)).hasSize(1);
            assertThat(context.getBean(EnvironmentEligibilityPort.class)).isInstanceOf(MockEligibilityAdapter.class);
            assertThat(context.getBean(AttemptDeadlinePort.class).deadlineOf(ATTEMPT))
                    .contains(Instant.parse("2026-10-03T12:00:00Z"));
            assertThat(context.getBean(AttemptClosePort.class)).isInstanceOf(MockAttemptCloseAdapter.class);
            assertThat(context.getBeansOfType(GitRemotePort.class)).hasSize(1);
            assertThat(context.getBean(GitRemotePort.class)).isInstanceOf(MockGitRemoteAdapter.class);
        });
    }

    @Test
    void disablingTheMocksExplicitlySelectsConfiguredGitRemote() {
        runner.withPropertyValues("app.assessment.mock.enabled=false").run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBeansOfType(GitRemotePort.class)).hasSize(1);
                    assertThat(context.getBean(GitRemotePort.class)).isInstanceOf(ConfiguredGitRemoteAdapter.class);
                });
    }
}
