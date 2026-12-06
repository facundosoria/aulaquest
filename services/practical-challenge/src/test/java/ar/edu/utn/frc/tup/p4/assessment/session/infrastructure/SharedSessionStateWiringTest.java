package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.SignatureChallengePort;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/** Which store and counters a deployment gets, from {@link SharedSessionState} (S3-HU16). */
class SharedSessionStateWiringTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withBean(Clock.class, Clock::systemUTC)
            .withBean(JdbcTemplate.class, () -> mock(JdbcTemplate.class))
            .withBean(PlatformTransactionManager.class, () -> mock(PlatformTransactionManager.class))
            .withUserConfiguration(InMemorySignatureChallengeStore.class, JdbcSignatureChallengeStore.class,
                    InMemorySlidingWindowCounterFactory.class, JdbcSlidingWindowCounterFactory.class);

    @Test
    @DisplayName("Without Flyway (dev on H2, the tests) the state stays in the memory of the instance")
    void keepsTheStateInMemoryWithoutFlyway() {
        runner.withPropertyValues("spring.flyway.enabled=false").run(context -> {
            assertThat(context).getBean(SignatureChallengePort.class)
                    .isInstanceOf(InMemorySignatureChallengeStore.class);
            assertThat(context.getBean(SlidingWindowCounterFactory.class).create("b", 1, Duration.ofMinutes(1)))
                    .isInstanceOf(SlidingWindowRateLimiter.class);
        });
    }

    @Test
    @DisplayName("Where Flyway runs (prod on PostgreSQL) the state is shared by every replica")
    void sharesTheStateWhereFlywayRuns() {
        runner.withPropertyValues("spring.flyway.enabled=true").run(context -> {
            assertThat(context).getBean(SignatureChallengePort.class)
                    .isInstanceOf(JdbcSignatureChallengeStore.class);
            assertThat(context.getBean(SlidingWindowCounterFactory.class).create("b", 1, Duration.ofMinutes(1)))
                    .isInstanceOf(JdbcSlidingWindowRateLimiter.class);
        });
    }

    @Test
    @DisplayName("The explicit property wins over Flyway, both ways")
    void theExplicitPropertyWins() {
        runner.withPropertyValues("spring.flyway.enabled=true", "app.assessment.shared-state.enabled=false")
                .run(context -> assertThat(context).getBean(SignatureChallengePort.class)
                        .isInstanceOf(InMemorySignatureChallengeStore.class));
        runner.withPropertyValues("spring.flyway.enabled=false", "app.assessment.shared-state.enabled=true")
                .run(context -> assertThat(context).getBean(SignatureChallengePort.class)
                        .isInstanceOf(JdbcSignatureChallengeStore.class));
    }
}
