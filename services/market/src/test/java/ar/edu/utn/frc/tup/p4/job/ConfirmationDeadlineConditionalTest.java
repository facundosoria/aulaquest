package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.ConfirmationDeadlineService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * Context-level coverage for {@link ConfirmationDeadlineJob}'s
 * {@code @ConditionalOnProperty} toggle (US-7697 T03):
 * {@code purchase.confirmation-deadline.enabled=false} yields no bean, while
 * {@code true} or an omitted property (matchIfMissing=true) both yield it.
 */
class ConfirmationDeadlineConditionalTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(ConfirmationDeadlineJob.class, ServiceConfig.class);

    @Test
    @DisplayName("purchase.confirmation-deadline.enabled=false yields no ConfirmationDeadlineJob bean")
    void contextLoads_shouldNotCreateJobBean_whenDisabled() {
        contextRunner.withPropertyValues("purchase.confirmation-deadline.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(ConfirmationDeadlineJob.class));
    }

    @Test
    @DisplayName("purchase.confirmation-deadline.enabled=true yields the ConfirmationDeadlineJob bean")
    void contextLoads_shouldCreateJobBean_whenEnabled() {
        contextRunner.withPropertyValues("purchase.confirmation-deadline.enabled=true")
                .run(context -> assertThat(context).hasSingleBean(ConfirmationDeadlineJob.class));
    }

    @Test
    @DisplayName("An omitted property still yields the bean, per matchIfMissing=true")
    void contextLoads_shouldCreateJobBean_whenPropertyOmitted() {
        contextRunner.run(context -> assertThat(context).hasSingleBean(ConfirmationDeadlineJob.class));
    }

    /**
     * Supplies the mocked {@link ConfirmationDeadlineService} collaborator
     * that {@link ConfirmationDeadlineJob}'s constructor requires.
     */
    @Configuration
    static class ServiceConfig {

        @Bean
        ConfirmationDeadlineService confirmationDeadlineService() {
            return mock(ConfirmationDeadlineService.class);
        }
    }
}
