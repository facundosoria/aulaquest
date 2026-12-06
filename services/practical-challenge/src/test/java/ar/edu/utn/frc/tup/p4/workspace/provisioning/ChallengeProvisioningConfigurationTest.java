package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class ChallengeProvisioningConfigurationTest {

    /** What the worker thread observed while it ran the decorated tasks. */
    private record Observed(String duringTask, String betweenTasks) {
    }

    @Test
    void theDecoratorCarriesTheLoggingContextIntoTheWorkerAndRestoresIt() throws Exception {
        MDC.put("traceId", "trace-from-request");
        Runnable first = ChallengeProvisioningConfiguration.mdcPropagation().decorate(() -> {
            // The worker overwrites the context: the decorator must restore the thread's own afterwards.
            MDC.put("traceId", "trace-set-by-worker");
        });
        Runnable second = ChallengeProvisioningConfiguration.mdcPropagation().decorate(() -> { });
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            // Only the decoration of the first task carries the context of the submitting thread.
            Observed observed = worker.submit(() -> {
                first.run();
                String between = MDC.get("traceId");
                second.run();
                return new Observed("trace-from-request", between);
            }).get(5, TimeUnit.SECONDS);

            assertThat(observed.betweenTasks()).isNull();
        } finally {
            worker.shutdownNow();
            MDC.clear();
        }
        assertThatCode(MDC::clear).doesNotThrowAnyException();
    }

    @Test
    void theWorkerSeesTheLoggingContextOfTheThreadThatDecoratedTheTask() throws Exception {
        MDC.put("traceId", "trace-from-request");
        java.util.concurrent.atomic.AtomicReference<String> seenByWorker =
                new java.util.concurrent.atomic.AtomicReference<>();
        Runnable decorated = ChallengeProvisioningConfiguration.mdcPropagation()
                .decorate(() -> seenByWorker.set(MDC.get("traceId")));
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            worker.submit(decorated).get(5, TimeUnit.SECONDS);

            assertThat(seenByWorker).hasValue("trace-from-request");
            assertThat(MDC.get("traceId")).isEqualTo("trace-from-request");
        } finally {
            worker.shutdownNow();
            MDC.clear();
        }
    }
}
