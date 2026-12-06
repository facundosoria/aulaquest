package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.AuctionOpeningService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * Context-level coverage for {@link AuctionOpeningJob}'s
 * {@code @ConditionalOnProperty} toggle (US-8394 T03, Task-8410):
 * {@code market.auctions.opening.enabled=false} yields no bean, while
 * {@code true} or an omitted property (matchIfMissing=true) both yield it.
 */
class AuctionOpeningJobConditionalTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(AuctionOpeningJob.class, ServiceConfig.class);

    @Test
    @DisplayName("market.auctions.opening.enabled=false yields no AuctionOpeningJob bean")
    void contextLoads_shouldNotCreateJobBean_whenDisabled() {
        contextRunner.withPropertyValues("market.auctions.opening.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(AuctionOpeningJob.class));
    }

    @Test
    @DisplayName("market.auctions.opening.enabled=true yields the AuctionOpeningJob bean")
    void contextLoads_shouldCreateJobBean_whenEnabled() {
        contextRunner.withPropertyValues("market.auctions.opening.enabled=true")
                .run(context -> assertThat(context).hasSingleBean(AuctionOpeningJob.class));
    }

    @Test
    @DisplayName("An omitted property still yields the bean, per matchIfMissing=true")
    void contextLoads_shouldCreateJobBean_whenPropertyOmitted() {
        contextRunner.run(context -> assertThat(context).hasSingleBean(AuctionOpeningJob.class));
    }

    /**
     * Supplies the mocked {@link AuctionOpeningService} that
     * {@link AuctionOpeningJob}'s constructor requires.
     */
    @Configuration
    static class ServiceConfig {

        @Bean
        AuctionOpeningService auctionOpeningService() {
            return mock(AuctionOpeningService.class);
        }
    }
}
