package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.AuctionClosureService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * Context-level coverage for {@link AuctionClosureJob}'s
 * {@code @ConditionalOnProperty} toggle (Task-8417):
 * {@code market.auctions.closure.enabled=false} yields no bean, while
 * {@code true} or an omitted property (matchIfMissing=true) both yield it.
 */
class AuctionClosureJobConditionalTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(AuctionClosureJob.class, ServiceConfig.class);

    @Test
    @DisplayName("market.auctions.closure.enabled=false yields no AuctionClosureJob bean")
    void contextLoads_shouldNotCreateJobBean_whenDisabled() {
        contextRunner.withPropertyValues("market.auctions.closure.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(AuctionClosureJob.class));
    }

    @Test
    @DisplayName("market.auctions.closure.enabled=true yields the AuctionClosureJob bean")
    void contextLoads_shouldCreateJobBean_whenEnabled() {
        contextRunner.withPropertyValues("market.auctions.closure.enabled=true")
                .run(context -> assertThat(context).hasSingleBean(AuctionClosureJob.class));
    }

    @Test
    @DisplayName("An omitted property still yields the bean, per matchIfMissing=true")
    void contextLoads_shouldCreateJobBean_whenPropertyOmitted() {
        contextRunner.run(context -> assertThat(context).hasSingleBean(AuctionClosureJob.class));
    }

    /**
     * Supplies the mocked {@link AuctionClosureService} that
     * {@link AuctionClosureJob}'s constructor requires.
     */
    @Configuration
    static class ServiceConfig {

        @Bean
        AuctionClosureService auctionClosureService() {
            return mock(AuctionClosureService.class);
        }
    }
}
