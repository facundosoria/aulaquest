package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderClientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderRateLimitException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkspaceRetryPolicyTest {

    private final List<Long> waits = new ArrayList<>();

    private final WorkspaceRetryPolicy policy = new WorkspaceRetryPolicy(2, waits::add, () -> 0L);

    @Test
    void retriesAServerErrorWithExponentialBackoff() {
        AtomicInteger calls = new AtomicInteger();
        String result = policy.execute(() -> {
            if (calls.incrementAndGet() < 3) {
                throw new ProviderTransientException("provider is down");
            }
            return "ok";
        });

        assertThat(result).isEqualTo("ok");
        assertThat(calls).hasValue(3);
        assertThat(waits).containsExactly(500L, 1000L);
    }

    @Test
    void retriesARateLimitAndHonoursItsRetryAfterHint() {
        AtomicInteger calls = new AtomicInteger();
        String result = policy.execute(() -> {
            if (calls.incrementAndGet() < 2) {
                throw new ProviderRateLimitException("rate limited", 2);
            }
            return "ok";
        });

        assertThat(result).isEqualTo("ok");
        assertThat(waits).containsExactly(2000L);
    }

    @Test
    void retriesARateLimitWithoutAHintUsingTheExponentialBackoff() {
        AtomicInteger calls = new AtomicInteger();
        String result = policy.execute(() -> {
            if (calls.incrementAndGet() < 2) {
                throw new ProviderRateLimitException("rate limited", 0);
            }
            return "ok";
        });

        assertThat(result).isEqualTo("ok");
        assertThat(calls).hasValue(2);
        assertThat(waits).containsExactly(500L);
    }

    @Test
    void doesNotRetryAClientError() {
        AtomicInteger calls = new AtomicInteger();

        assertThatThrownBy(() -> policy.execute(() -> {
            calls.incrementAndGet();
            throw new ProviderClientException("bad request");
        })).isInstanceOf(ProviderClientException.class);

        assertThat(calls).hasValue(1);
        assertThat(waits).isEmpty();
    }

    @Test
    void doesNotRetryAConflict() {
        AtomicInteger calls = new AtomicInteger();

        assertThatThrownBy(() -> policy.execute(() -> {
            calls.incrementAndGet();
            throw new RepositoryConflictException("not a fast forward");
        })).isInstanceOf(RepositoryConflictException.class);

        assertThat(calls).hasValue(1);
        assertThat(waits).isEmpty();
    }

    @Test
    void stopsAfterTheConfiguredRetryBound() {
        AtomicInteger calls = new AtomicInteger();

        assertThatThrownBy(() -> policy.execute(() -> {
            calls.incrementAndGet();
            throw new ProviderTransientException("provider is down");
        })).isInstanceOf(ProviderTransientException.class);

        assertThat(calls).hasValue(3);
        assertThat(waits).containsExactly(500L, 1000L);
    }

    @Test
    void capsTheWholeWaitingToTheConfiguredBudget() {
        List<Long> bounded = new ArrayList<>();
        WorkspaceRetryPolicy boundedPolicy = new WorkspaceRetryPolicy(2, 600L, bounded::add, () -> 0L);
        AtomicInteger calls = new AtomicInteger();

        assertThatThrownBy(() -> boundedPolicy.execute(() -> {
            calls.incrementAndGet();
            throw new ProviderTransientException("provider is down");
        })).isInstanceOf(ProviderTransientException.class);

        assertThat(calls).hasValue(3);
        assertThat(bounded).containsExactly(500L, 100L);
    }

    @Test
    void doesNotSleepPastTheBudgetForARateLimitHint() {
        List<Long> bounded = new ArrayList<>();
        WorkspaceRetryPolicy boundedPolicy = new WorkspaceRetryPolicy(2, 600L, bounded::add, () -> 0L);
        AtomicInteger calls = new AtomicInteger();

        assertThatThrownBy(() -> boundedPolicy.execute(() -> {
            calls.incrementAndGet();
            throw new ProviderRateLimitException("rate limited", 2);
        })).isInstanceOf(ProviderRateLimitException.class);

        assertThat(calls).hasValue(2);
        assertThat(bounded).containsExactly(600L);
    }
}
