package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.services.impl.CoalescingOutboxRelayRunner;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * GitHub #358 / Task #14241: every relay run goes through one serialized path, and requests coalesce. A manual
 * executor holds the submitted tasks so each test decides when a run happens, with no threads or sleeps.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("GitHub #358 / Task #14241: CoalescingOutboxRelayRunner")
class CoalescingOutboxRelayRunnerTest {

    @Mock
    private OutboxRelayService relayService;

    private ManualExecutor executor;

    private CoalescingOutboxRelayRunner runner;

    private ScriptedLock lock;

    @BeforeEach
    void setUp() {
        executor = new ManualExecutor();
        lock = new ScriptedLock();
        runner = runnerWith(lock, 3);
    }

    private CoalescingOutboxRelayRunner runnerWith(OutboxRelayClusterLock clusterLock, int maxRetries) {
        MessagingProperties properties = new MessagingProperties();
        properties.getRelay().setLockRetryDelayMs(0);
        properties.getRelay().setLockMaxRetries(maxRetries);
        return new CoalescingOutboxRelayRunner(relayService, executor, clusterLock, properties);
    }

    @Test
    @DisplayName("Task #14249: the lock held elsewhere on the first try and free on the second runs exactly once")
    void lockMissedThenTaken_should_runOnce() {
        lock.answer(false, true);

        runner.requestRun();
        executor.runAll();

        verify(relayService, times(1)).relayPendingEvents();
        assertThat(lock.tries()).isEqualTo(2);
    }

    @Test
    @DisplayName("Task #14249: the lock held elsewhere on every try never relays, tries 1 + max times, and gives up")
    void lockMissedEveryTime_should_giveUpWithoutRelaying() {
        lock.answer(false, false, false, false);

        runner.requestRun();
        executor.runAll();

        verify(relayService, never()).relayPendingEvents();
        assertThat(lock.tries()).isEqualTo(4);

        lock.answer(true);
        runner.requestRun();
        executor.runAll();

        verify(relayService, times(1)).relayPendingEvents();
    }

    @Test
    @DisplayName("Task #14249: with no retries configured a miss gives up at once")
    void noRetries_should_tryOnce() {
        runner = runnerWith(lock, 0);
        lock.answer(false);

        runner.requestRun();
        executor.runAll();

        verify(relayService, never()).relayPendingEvents();
        assertThat(lock.tries()).isEqualTo(1);
    }

    @Test
    @DisplayName("Task #14249: a lock that cannot be tried is logged like a failed run and the next request runs")
    void lockThatThrows_should_notStopTheRunner() {
        runner = runnerWith(run -> {
            throw new IllegalStateException("database down");
        }, 3);

        runner.requestRun();
        executor.runAll();

        verify(relayService, never()).relayPendingEvents();
        runner = runnerWith(lock, 3);
        runner.requestRun();
        executor.runAll();
        verify(relayService, times(1)).relayPendingEvents();
    }

    @Test
    @DisplayName("requests made before the run starts are merged into one run")
    void requestsBeforeTheRun_should_mergeIntoOne() {
        runner.requestRun();
        runner.requestRun();
        runner.requestRun();

        assertThat(executor.queued()).isEqualTo(1);
        verify(relayService, never()).relayPendingEvents();

        executor.runAll();

        verify(relayService, times(1)).relayPendingEvents();
        assertThat(executor.queued()).isZero();
    }

    @Test
    @DisplayName("requests made during a run cause exactly one follow-up run, after it")
    void requestsDuringARun_should_causeExactlyOneFollowUp() {
        AtomicInteger running = new AtomicInteger();
        AtomicInteger maxConcurrent = new AtomicInteger();
        AtomicInteger calls = new AtomicInteger();
        doAnswer(invocation -> {
            maxConcurrent.accumulateAndGet(running.incrementAndGet(), Math::max);
            if (calls.incrementAndGet() == 1) {
                runner.requestRun();
                runner.requestRun();
            }
            running.decrementAndGet();
            return null;
        }).when(relayService).relayPendingEvents();

        runner.requestRun();
        executor.runNext();

        assertThat(executor.queued()).as("follow-up runs queued").isEqualTo(1);

        executor.runAll();

        verify(relayService, times(2)).relayPendingEvents();
        assertThat(maxConcurrent.get()).isEqualTo(1);
        assertThat(executor.queued()).isZero();
    }

    @Test
    @DisplayName("a request after a run has finished starts a new run")
    void requestAfterARun_should_startANewRun() {
        runner.requestRun();
        executor.runAll();

        runner.requestRun();

        assertThat(executor.queued()).isEqualTo(1);
        executor.runAll();
        verify(relayService, times(2)).relayPendingEvents();
    }

    @Test
    @DisplayName("a failed run is swallowed and the next request still runs")
    void failedRun_should_notStopTheRunner() {
        doThrow(new IllegalStateException("database down")).doNothing().when(relayService).relayPendingEvents();

        runner.requestRun();
        executor.runAll();
        runner.requestRun();
        executor.runAll();

        verify(relayService, times(2)).relayPendingEvents();
    }

    @Test
    @DisplayName("a rejected submit (shutdown) resets the flag so a later request can submit again")
    void rejectedSubmit_should_resetTheFlag() {
        executor.rejectNext();

        runner.requestRun();

        assertThat(executor.queued()).isZero();

        runner.requestRun();

        assertThat(executor.queued()).isEqualTo(1);
        executor.runAll();
        verify(relayService, times(1)).relayPendingEvents();
    }

    /**
     * Lock that answers a scripted sequence of takes ({@code true}) and misses ({@code false}), then always takes.
     * Runs the relay itself on a take, like the real lock.
     */
    private static final class ScriptedLock implements OutboxRelayClusterLock {

        private final Deque<Boolean> answers = new ArrayDeque<>();

        private int tries;

        void answer(Boolean... script) {
            answers.clear();
            answers.addAll(List.of(script));
            tries = 0;
        }

        int tries() {
            return tries;
        }

        @Override
        public boolean runExclusively(Runnable run) {
            tries++;
            boolean taken = answers.isEmpty() || answers.removeFirst();
            if (taken) {
                run.run();
            }
            return taken;
        }
    }

    /**
     * Executor that only queues tasks; the test runs them explicitly, one by one, on its own thread.
     */
    private static final class ManualExecutor implements TaskExecutor {

        private final Deque<Runnable> tasks = new ArrayDeque<>();

        private boolean rejectNext;

        @Override
        public void execute(Runnable task) {
            if (rejectNext) {
                rejectNext = false;
                throw new TaskRejectedException("executor shut down");
            }
            tasks.addLast(task);
        }

        void rejectNext() {
            rejectNext = true;
        }

        int queued() {
            return tasks.size();
        }

        void runNext() {
            tasks.removeFirst().run();
        }

        void runAll() {
            while (!tasks.isEmpty()) {
                runNext();
            }
        }
    }
}
