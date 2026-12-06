package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.AuctionLoserReleaseService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * Context-level coverage for {@link AuctionLoserReleaseJob}'s
 * {@code @ConditionalOnProperty} toggle (US #8397, Task #8419):
 * {@code market.auctions.loser-release.enabled=false} yields no bean, while
 * {@code true} or an omitted property (matchIfMissing=true) both yield it.
 */
class AuctionLoserReleaseJobConditionalTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(AuctionLoserReleaseJob.class, ServiceConfig.class);

    @Test
    @DisplayName("market.auctions.loser-release.enabled=false yields no AuctionLoserReleaseJob bean")
    void contextLoads_shouldNotCreateJobBean_whenDisabled() {
        contextRunner.withPropertyValues("market.auctions.loser-release.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(AuctionLoserReleaseJob.class));
    }

    @Test
    @DisplayName("market.auctions.loser-release.enabled=true yields the AuctionLoserReleaseJob bean")
    void contextLoads_shouldCreateJobBean_whenEnabled() {
        contextRunner.withPropertyValues("market.auctions.loser-release.enabled=true")
                .run(context -> assertThat(context).hasSingleBean(AuctionLoserReleaseJob.class));
    }

    @Test
    @DisplayName("An omitted property still yields the bean, per matchIfMissing=true")
    void contextLoads_shouldCreateJobBean_whenPropertyOmitted() {
        contextRunner.run(context -> assertThat(context).hasSingleBean(AuctionLoserReleaseJob.class));
    }

    /**
     * Supplies the mocked {@link AuctionLoserReleaseService} that
     * {@link AuctionLoserReleaseJob}'s constructor requires.
     */
    @Configuration
    static class ServiceConfig {

        @Bean
        AuctionLoserReleaseService auctionLoserReleaseService() {
            return mock(AuctionLoserReleaseService.class);
        }
    }
}
