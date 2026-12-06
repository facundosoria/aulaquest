package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.BankHoldReconciliationService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * Context-level coverage for {@link BankHoldReconciliationJob}'s
 * {@code @ConditionalOnProperty} toggle (change 4, design "Job toggle"):
 * {@code bank-hold.reconciliation.enabled=false} yields no bean, while
 * {@code true} or an omitted property (matchIfMissing=true) both yield it.
 */
class BankHoldReconciliationConditionalTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(BankHoldReconciliationJob.class, ServiceConfig.class);

    @Test
    @DisplayName("bank-hold.reconciliation.enabled=false yields no BankHoldReconciliationJob bean")
    void contextLoads_shouldNotCreateJobBean_whenDisabled() {
        contextRunner.withPropertyValues("bank-hold.reconciliation.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(BankHoldReconciliationJob.class));
    }

    @Test
    @DisplayName("bank-hold.reconciliation.enabled=true yields the BankHoldReconciliationJob bean")
    void contextLoads_shouldCreateJobBean_whenEnabled() {
        contextRunner.withPropertyValues("bank-hold.reconciliation.enabled=true")
                .run(context -> assertThat(context).hasSingleBean(BankHoldReconciliationJob.class));
    }

    @Test
    @DisplayName("An omitted property still yields the bean, per matchIfMissing=true")
    void contextLoads_shouldCreateJobBean_whenPropertyOmitted() {
        contextRunner.run(context -> assertThat(context).hasSingleBean(BankHoldReconciliationJob.class));
    }

    /**
     * Supplies the mocked {@link BankHoldReconciliationService} collaborator
     * that {@link BankHoldReconciliationJob}'s constructor requires.
     */
    @Configuration
    static class ServiceConfig {

        @Bean
        BankHoldReconciliationService bankHoldReconciliationService() {
            return mock(BankHoldReconciliationService.class);
        }
    }
}
