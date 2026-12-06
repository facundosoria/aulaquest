package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.HoldRequestTimeoutService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * Context-level coverage for {@link HoldRequestTimeoutJob}'s
 * {@code @ConditionalOnProperty} toggle (US-10510):
 * {@code purchase.hold-request-timeout.enabled=false} yields no bean, while
 * {@code true} or an omitted property (matchIfMissing=true) both yield it.
 */
class HoldRequestTimeoutConditionalTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(HoldRequestTimeoutJob.class, ServiceConfig.class);

    @Test
    @DisplayName("purchase.hold-request-timeout.enabled=false yields no HoldRequestTimeoutJob bean")
    void contextLoads_shouldNotCreateJobBean_whenDisabled() {
        contextRunner.withPropertyValues("purchase.hold-request-timeout.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(HoldRequestTimeoutJob.class));
    }

    @Test
    @DisplayName("purchase.hold-request-timeout.enabled=true yields the HoldRequestTimeoutJob bean")
    void contextLoads_shouldCreateJobBean_whenEnabled() {
        contextRunner.withPropertyValues("purchase.hold-request-timeout.enabled=true")
                .run(context -> assertThat(context).hasSingleBean(HoldRequestTimeoutJob.class));
    }

    @Test
    @DisplayName("An omitted property still yields the bean, per matchIfMissing=true")
    void contextLoads_shouldCreateJobBean_whenPropertyOmitted() {
        contextRunner.run(context -> assertThat(context).hasSingleBean(HoldRequestTimeoutJob.class));
    }

    /**
     * Supplies the mocked {@link HoldRequestTimeoutService} collaborator
     * that {@link HoldRequestTimeoutJob}'s constructor requires.
     */
    @Configuration
    static class ServiceConfig {

        @Bean
        HoldRequestTimeoutService holdRequestTimeoutService() {
            return mock(HoldRequestTimeoutService.class);
        }
    }
}
