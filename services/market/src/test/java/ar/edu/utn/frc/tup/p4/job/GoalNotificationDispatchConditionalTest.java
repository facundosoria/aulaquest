package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.GoalNotificationDispatchService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * Context-level test for {@link GoalNotificationDispatchJob}'s conditional configuration
 * (US-9479 T02 / Task-9560).
 */
class GoalNotificationDispatchConditionalTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(GoalNotificationDispatchJob.class, ServiceConfig.class);

    @Test
    @DisplayName("market.goals.notifications.dispatch.enabled=false yields no GoalNotificationDispatchJob bean")
    void contextLoads_shouldNotCreateJobBean_whenDisabled() {
        contextRunner.withPropertyValues("market.goals.notifications.dispatch.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(GoalNotificationDispatchJob.class));
    }

    @Test
    @DisplayName("market.goals.notifications.dispatch.enabled=true yields the GoalNotificationDispatchJob bean")
    void contextLoads_shouldCreateJobBean_whenEnabled() {
        contextRunner.withPropertyValues("market.goals.notifications.dispatch.enabled=true")
                .run(context -> assertThat(context).hasSingleBean(GoalNotificationDispatchJob.class));
    }

    @Test
    @DisplayName("An omitted property still yields the bean, per matchIfMissing=true")
    void contextLoads_shouldCreateJobBean_whenPropertyOmitted() {
        contextRunner.run(context -> assertThat(context).hasSingleBean(GoalNotificationDispatchJob.class));
    }

    @Configuration
    static class ServiceConfig {

        @Bean
        GoalNotificationDispatchService goalNotificationDispatchService() {
            return mock(GoalNotificationDispatchService.class);
        }
    }
}
