package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.GoalClosingSoonService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * Context-level coverage for {@link GoalClosingSoonJob}'s
 * {@code @ConditionalOnProperty} toggle (US-9479 T03 / Task-9561):
 * {@code market.goals.closing-soon.enabled=false} yields no bean, while
 * {@code true} or an omitted property (matchIfMissing=true) both yield it.
 */
@DisplayName("GoalClosingSoonConditionalTest")
class GoalClosingSoonConditionalTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(GoalClosingSoonJob.class, ServiceConfig.class);

    @Test
    @DisplayName("market.goals.closing-soon.enabled=false yields no GoalClosingSoonJob bean")
    void contextLoads_shouldNotCreateJobBean_whenDisabled() {
        contextRunner.withPropertyValues("market.goals.closing-soon.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(GoalClosingSoonJob.class));
    }

    @Test
    @DisplayName("market.goals.closing-soon.enabled=true yields the GoalClosingSoonJob bean")
    void contextLoads_shouldCreateJobBean_whenEnabled() {
        contextRunner.withPropertyValues("market.goals.closing-soon.enabled=true")
                .run(context -> assertThat(context).hasSingleBean(GoalClosingSoonJob.class));
    }

    @Test
    @DisplayName("An omitted property still yields the bean, per matchIfMissing=true")
    void contextLoads_shouldCreateJobBean_whenPropertyOmitted() {
        contextRunner.run(context -> assertThat(context).hasSingleBean(GoalClosingSoonJob.class));
    }

    /**
     * Supplies the mocked {@link GoalClosingSoonService} collaborator
     * that {@link GoalClosingSoonJob}'s constructor requires.
     */
    @Configuration
    static class ServiceConfig {

        @Bean
        GoalClosingSoonService goalClosingSoonService() {
            return mock(GoalClosingSoonService.class);
        }
    }
}
