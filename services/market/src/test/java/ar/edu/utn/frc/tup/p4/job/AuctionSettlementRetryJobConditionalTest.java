package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.AuctionSettlementRetryService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * Context-level coverage for {@link AuctionSettlementRetryJob}'s
 * {@code @ConditionalOnProperty} toggle (US #8397, Task #8419):
 * {@code market.auctions.settlement.enabled=false} yields no bean, while
 * {@code true} or an omitted property (matchIfMissing=true) both yield it.
 */
class AuctionSettlementRetryJobConditionalTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(AuctionSettlementRetryJob.class, ServiceConfig.class);

    @Test
    @DisplayName("market.auctions.settlement.enabled=false yields no AuctionSettlementRetryJob bean")
    void contextLoads_shouldNotCreateJobBean_whenDisabled() {
        contextRunner.withPropertyValues("market.auctions.settlement.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(AuctionSettlementRetryJob.class));
    }

    @Test
    @DisplayName("market.auctions.settlement.enabled=true yields the AuctionSettlementRetryJob bean")
    void contextLoads_shouldCreateJobBean_whenEnabled() {
        contextRunner.withPropertyValues("market.auctions.settlement.enabled=true")
                .run(context -> assertThat(context).hasSingleBean(AuctionSettlementRetryJob.class));
    }

    @Test
    @DisplayName("An omitted property still yields the bean, per matchIfMissing=true")
    void contextLoads_shouldCreateJobBean_whenPropertyOmitted() {
        contextRunner.run(context -> assertThat(context).hasSingleBean(AuctionSettlementRetryJob.class));
    }

    /**
     * Supplies the mocked {@link AuctionSettlementRetryService} that
     * {@link AuctionSettlementRetryJob}'s constructor requires.
     */
    @Configuration
    static class ServiceConfig {

        @Bean
        AuctionSettlementRetryService auctionWinnerSettlementService() {
            return mock(AuctionSettlementRetryService.class);
        }
    }
}
