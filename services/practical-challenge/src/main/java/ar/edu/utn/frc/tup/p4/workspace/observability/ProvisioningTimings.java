package ar.edu.utn.frc.tup.p4.workspace.observability;

import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.function.Supplier;

/**
 * Timing of the repository provisioning flows (challenge creation and attempt
 * start). Every measurement is one structured INFO line on the
 * {@value #LOGGER_NAME} logger and, when the application has a meter registry,
 * a Micrometer timer. Only flow, phase, repository or resource names, counts
 * and durations are reported: never a token, a file name or a file content.
 *
 * <p>Logger: {@code provisioning.timing}. Lines:
 * <ul>
 * <li>{@code phase flow=.. phase=.. subject=.. outcome=ok|error duration_ms=..}</li>
 * <li>{@code github_call method=.. path=.. status=.. duration_ms=..}</li>
 * <li>{@code head_wait flow=.. subject=.. polls=.. waited_ms=.. outcome=ready|gave_up}</li>
 * <li>{@code read_blobs ..} is emitted by the adapter</li>
 * </ul>
 * Meters: {@value #PHASE_TIMER} (tags flow, phase, outcome), {@value #GITHUB_TIMER}
 * (tags method, path, status) and {@value #HEAD_POLLS} (tag flow).
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class ProvisioningTimings {

    /** Name of the logger every timing line goes through. */
    public static final String LOGGER_NAME = "provisioning.timing";

    /** Timer of a phase of a provisioning flow. */
    public static final String PHASE_TIMER = "provisioning.phase";

    /** Timer of one call to the Git provider. */
    public static final String GITHUB_TIMER = "provisioning.github.call";

    /** Distribution of the polls a generated repository head needed. */
    public static final String HEAD_POLLS = "provisioning.head.wait.polls";

    /** Flow of the creation of a challenge and its template repository. */
    public static final String FLOW_CHALLENGE_CREATE = "challenge_create";

    /** Flow of the start of an attempt and its student repository. */
    public static final String FLOW_ATTEMPT_START = "attempt_start";

    /** Flow of the submit of an attempt: head, tree read, freeze and hand-over to the sandbox. */
    public static final String FLOW_ATTEMPT_SUBMIT = "attempt_submit";

    /** Flow of the read of the template files of a challenge. */
    public static final String FLOW_TEMPLATE_READ = "template_read";

    /** Logger of every timing line. */
    private static final Logger LOG = LoggerFactory.getLogger(LOGGER_NAME);

    /** Nanoseconds in a millisecond. */
    private static final long NANOS_PER_MILLISECOND = 1_000_000L;

    /** Registry, if the application has one. */
    private final ObjectProvider<MeterRegistry> registry;

    /**
     * Creates the timings on top of the optional meter registry.
     * @param meterRegistry the registry, if the application has one
     */
    @Autowired
    public ProvisioningTimings(ObjectProvider<MeterRegistry> meterRegistry) {
        this.registry = meterRegistry;
    }

    /**
     * Creates timings that only log, for collaborators built without Spring.
     * @return timings without a meter registry
     */
    public static ProvisioningTimings logOnly() {
        return new ProvisioningTimings(null);
    }

    /**
     * Runs and times a phase of a flow.
     * @param flow the flow, such as {@link #FLOW_CHALLENGE_CREATE}
     * @param phase the phase name, a short stable token
     * @param subject the resource the phase works on (repository or challenge id), never a secret
     * @param action the work of the phase
     * @param <T> the result type
     * @return what the action returned
     */
    public <T> T phase(String flow, String phase, String subject, Supplier<T> action) {
        long startedAt = System.nanoTime();
        String outcome = "error";
        try {
            T result = action.get();
            outcome = "ok";
            return result;
        } finally {
            long elapsed = System.nanoTime() - startedAt;
            LOG.info("phase flow={} phase={} subject={} outcome={} duration_ms={}",
                    flow, phase, subject, outcome, elapsed / NANOS_PER_MILLISECOND);
            record(flow, phase, outcome, elapsed);
        }
    }

    /**
     * Runs and times a phase that returns nothing.
     * @param flow the flow
     * @param phase the phase name
     * @param subject the resource the phase works on
     * @param action the work of the phase
     */
    public void phase(String flow, String phase, String subject, Runnable action) {
        phase(flow, phase, subject, () -> {
            action.run();
            return null;
        });
    }

    /**
     * Records one call to the Git provider.
     * @param method the HTTP method
     * @param path the path template, never the expanded path
     * @param status the HTTP status, {@code ok} for a success or {@code none} when there was no answer
     * @param elapsedNanos the duration of the call
     */
    public void githubCall(String method, String path, String status, long elapsedNanos) {
        // A tree read issues one blob call per file: those stay out of INFO.
        if (path.contains("/git/blobs/")) {
            LOG.debug("github_call method={} path={} status={} duration_ms={}",
                    method, path, status, elapsedNanos / NANOS_PER_MILLISECOND);
        } else {
            LOG.info("github_call method={} path={} status={} duration_ms={}",
                    method, path, status, elapsedNanos / NANOS_PER_MILLISECOND);
        }
        if (registry != null) {
            registry.ifAvailable(meters -> Timer.builder(GITHUB_TIMER)
                    .tag("method", method).tag("path", path).tag("status", status)
                    .register(meters).record(Duration.ofNanos(elapsedNanos)));
        }
    }

    /**
     * Records how long the head of a generated repository took to appear.
     * @param flow the flow
     * @param subject the repository
     * @param polls the number of head reads
     * @param waitedMillis the time spent waiting
     * @param ready whether the head appeared before the budget ran out
     */
    public void headWait(String flow, String subject, int polls, long waitedMillis, boolean ready) {
        LOG.info("head_wait flow={} subject={} polls={} waited_ms={} outcome={}",
                flow, subject, polls, waitedMillis, ready ? "ready" : "gave_up");
        if (registry != null) {
            registry.ifAvailable(meters -> DistributionSummary.builder(HEAD_POLLS)
                    .tag("flow", flow).register(meters).record(polls));
        }
    }

    private void record(String flow, String phase, String outcome, long elapsedNanos) {
        if (registry != null) {
            registry.ifAvailable(meters -> Timer.builder(PHASE_TIMER)
                    .tag("flow", flow).tag("phase", phase).tag("outcome", outcome)
                    .register(meters).record(Duration.ofNanos(elapsedNanos)));
        }
    }
}
