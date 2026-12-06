package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.support.MutableClock;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProvisioningRetryRateLimitedException;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProvisioningRetryLimiterTest {

    private static final Instant START = Instant.parse("2026-10-17T12:00:00Z");

    private final MutableClock clock = new MutableClock(START);

    private final ChallengeProvisioningProperties properties = new ChallengeProvisioningProperties();

    private final ProvisioningRetryLimiter limiter = new ProvisioningRetryLimiter(properties, clock);

    @Test
    void acceptsAsManyRetriesAsTheWindowAllows() {
        properties.setRetriesPerWindow(2);

        assertThatCode(() -> {
            limiter.acquire("challenge-1");
            limiter.acquire("challenge-1");
        }).doesNotThrowAnyException();
    }

    @Test
    void aReleasedRetryGivesItsCapacityBack() {
        properties.setRetriesPerWindow(1);
        Instant token = limiter.acquire("challenge-1");

        limiter.release("challenge-1", token);

        assertThatCode(() -> limiter.acquire("challenge-1")).doesNotThrowAnyException();
    }

    @Test
    void releasingOneRetryLeavesEveryOtherRetryCharged() {
        properties.setRetriesPerWindow(2);
        Instant released = limiter.acquire("challenge-1");
        limiter.acquire("challenge-1");
        limiter.release("challenge-1", released);

        assertThatCode(() -> limiter.acquire("challenge-1")).doesNotThrowAnyException();
        assertThatThrownBy(() -> limiter.acquire("challenge-1"))
                .isInstanceOf(ProvisioningRetryRateLimitedException.class);
    }

    @Test
    void refusesTheRetryOverTheBudgetAndSaysWhenToComeBack() {
        properties.setRetriesPerWindow(1);
        properties.setRetryWindow(Duration.ofMinutes(1));
        limiter.acquire("challenge-1");

        clock.advance(Duration.ofSeconds(20));

        assertThatThrownBy(() -> limiter.acquire("challenge-1"))
                .isInstanceOf(ProvisioningRetryRateLimitedException.class)
                .satisfies(thrown -> assertThat(
                        ((ProvisioningRetryRateLimitedException) thrown).getRetryAfterSeconds())
                        .isEqualTo(40));
    }

    @Test
    void forgetsTheRetriesTheWindowLeftBehind() {
        properties.setRetriesPerWindow(1);
        properties.setRetryWindow(Duration.ofMinutes(1));
        limiter.acquire("challenge-1");

        clock.advance(Duration.ofMinutes(1));

        assertThatCode(() -> limiter.acquire("challenge-1")).doesNotThrowAnyException();
    }

    @Test
    void evictsTheChallengesWhoseWindowExpiredOnceTheMapIsLarge() {
        properties.setRetryWindow(Duration.ofMinutes(1));
        for (int challenge = 0; challenge <= ProvisioningRetryLimiter.EVICTION_THRESHOLD; challenge++) {
            limiter.acquire("challenge-" + challenge);
        }
        assertThat(limiter.trackedChallenges()).isEqualTo(ProvisioningRetryLimiter.EVICTION_THRESHOLD + 1);

        clock.advance(Duration.ofMinutes(2));
        limiter.acquire("fresh");

        assertThat(limiter.trackedChallenges()).isEqualTo(1);
    }

    @Test
    void oneChallengeNeverSpendsAnotherOnesBudget() {
        properties.setRetriesPerWindow(1);
        limiter.acquire("challenge-1");

        assertThatCode(() -> limiter.acquire("challenge-2")).doesNotThrowAnyException();
    }
}
