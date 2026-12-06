package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.GoalClosureService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * Context-level coverage for {@link GoalClosureJob}'s {@code @ConditionalOnProperty}
 * toggle (US-9475 T01, Taiga task #9541):
 * {@code market.goals.closure.enabled=false} yields no bean, while
 * {@code true} or an omitted property (matchIfMissing=true) both yield it.
 */
class GoalClosureJobConditionalTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(GoalClosureJob.class, ServiceConfig.class);

    @Test
    @DisplayName("market.goals.closure.enabled=false yields no GoalClosureJob bean")
    void contextLoads_shouldNotCreateJobBean_whenDisabled() {
        contextRunner.withPropertyValues("market.goals.closure.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(GoalClosureJob.class));
    }

    @Test
    @DisplayName("market.goals.closure.enabled=true yields the GoalClosureJob bean")
    void contextLoads_shouldCreateJobBean_whenEnabled() {
        contextRunner.withPropertyValues("market.goals.closure.enabled=true")
                .run(context -> assertThat(context).hasSingleBean(GoalClosureJob.class));
    }

    @Test
    @DisplayName("An omitted property still yields the bean, per matchIfMissing=true")
    void contextLoads_shouldCreateJobBean_whenPropertyOmitted() {
        contextRunner.run(context -> assertThat(context).hasSingleBean(GoalClosureJob.class));
    }

    /**
     * Supplies the mocked {@link GoalClosureService} and {@link GoalRecoveryService}
     * collaborators that {@link GoalClosureJob}'s constructor requires.
     */
    @Configuration
    static class ServiceConfig {

        @Bean
        GoalClosureService goalClosureService() {
            return mock(GoalClosureService.class);
        }

        @Bean
        ar.edu.utn.frc.tup.p4.services.GoalRecoveryService goalRecoveryService() {
            return mock(ar.edu.utn.frc.tup.p4.services.GoalRecoveryService.class);
        }
    }
}
