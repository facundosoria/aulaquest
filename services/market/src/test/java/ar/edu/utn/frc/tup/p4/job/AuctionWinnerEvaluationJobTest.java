package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.AuctionWinnerEvaluationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Unit coverage for {@link AuctionWinnerEvaluationJob} (Task-8418): one
 * evaluation sweep per tick, runtime exceptions swallowed so the next tick is
 * the retry, and the {@code @ConditionalOnProperty} kill switch.
 */
@ExtendWith(MockitoExtension.class)
class AuctionWinnerEvaluationJobTest {

    @Mock
    private AuctionWinnerEvaluationService evaluationService;

    private AuctionWinnerEvaluationJob job;

    @BeforeEach
    void setUp() {
        job = new AuctionWinnerEvaluationJob(evaluationService);
    }

    @Test
    @DisplayName("tick delegates one evaluation sweep to the service")
    void tick_shouldDelegateToService() {
        job.evaluateWinners();

        verify(evaluationService, times(1)).evaluateWinners();
    }

    @Test
    @DisplayName("tick swallows an exception raised by the evaluation service")
    void tick_shouldSwallowException_whenServiceThrows() {
        doThrow(new IllegalStateException("database down")).when(evaluationService).evaluateWinners();

        assertThatCode(job::evaluateWinners).doesNotThrowAnyException();

        verify(evaluationService, times(1)).evaluateWinners();
    }

    @Test
    @DisplayName("market.auctions.winner-evaluation.enabled toggles the bean, enabled when omitted")
    void contextLoads_shouldHonourTheKillSwitch() {
        ApplicationContextRunner runner = new ApplicationContextRunner()
                .withUserConfiguration(AuctionWinnerEvaluationJob.class, ServiceConfig.class);

        runner.withPropertyValues("market.auctions.winner-evaluation.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(AuctionWinnerEvaluationJob.class));
        runner.withPropertyValues("market.auctions.winner-evaluation.enabled=true")
                .run(context -> assertThat(context).hasSingleBean(AuctionWinnerEvaluationJob.class));
        runner.run(context -> assertThat(context).hasSingleBean(AuctionWinnerEvaluationJob.class));
    }

    /** Supplies the mocked service the job's constructor requires. */
    @Configuration
    static class ServiceConfig {

        @Bean
        AuctionWinnerEvaluationService auctionWinnerEvaluationService() {
            return mock(AuctionWinnerEvaluationService.class);
        }
    }
}
