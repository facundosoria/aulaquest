package ar.edu.utn.frc.tup.p4.reporting.services.projection;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

/**
 * Settings of the cohort read model projector (#305, reporting.projection prefix).
 */
@Getter
@Setter
@NoArgsConstructor
@Validated
@Component
@ConfigurationProperties(prefix = "reporting.projection")
public class ReadModelProjectionProperties {

    /** Longest allowed interval: 5 minutes, below the 15 of PAR-23 by default. */
    public static final long MAX_FIXED_DELAY_MS = 300_000L;

    /** Default delay before the first run, in ms. */
    private static final long DEFAULT_INITIAL_DELAY_MS = 15_000L;

    /** Default pause between runs, in ms. */
    private static final long DEFAULT_FIXED_DELAY_MS = 60_000L;

    /** Default number of events per transaction. */
    private static final int DEFAULT_BATCH_SIZE = 500;

    /** Default number of batches per run. */
    private static final int DEFAULT_MAX_BATCHES_PER_RUN = 20;

    /** Default window left for the next run, in ms. */
    private static final long DEFAULT_SAFETY_LAG_MS = 5_000L;

    /** Default failures in a row before isolating, then skipping, an event. */
    private static final int DEFAULT_MAX_CONSECUTIVE_FAILURES = 3;

    /** Default pause between periodic risk refreshes, in ms (one hour). */
    private static final long DEFAULT_RISK_REFRESH_MS = 3_600_000L;

    /** Whether the scheduled projection runs. */
    private boolean enabled = true;

    /** Delay before the first run, in ms. */
    @Min(0)
    private long initialDelayMs = DEFAULT_INITIAL_DELAY_MS;

    /** Pause between the end of a run and the next one, in ms (5 minutes at most). */
    @Positive
    @Max(MAX_FIXED_DELAY_MS)
    private long fixedDelayMs = DEFAULT_FIXED_DELAY_MS;

    /** Maximum number of events projected per transaction. */
    @Positive
    private int batchSize = DEFAULT_BATCH_SIZE;

    /** Maximum number of batches per run, so a run never holds the scheduler. */
    @Positive
    private int maxBatchesPerRun = DEFAULT_MAX_BATCHES_PER_RUN;

    /** Events received in this last window wait for the next run, in ms. */
    @Min(0)
    private long safetyLagMs = DEFAULT_SAFETY_LAG_MS;

    /**
     * Failed runs in a row before projecting one event at a time; that many
     * failures of a single event skip it, so one bad event never stalls.
     */
    @Positive
    private int maxConsecutiveFailures = DEFAULT_MAX_CONSECUTIVE_FAILURES;

    /**
     * Pause between periodic risk refreshes of every course, in ms: without
     * new events only this moves an inactive student to YELLOW or RED.
     */
    @Positive
    private long riskRefreshMs = DEFAULT_RISK_REFRESH_MS;

    /**
     * Whether T02 ROSTER_UPDATED feeds the roster. While false (contract C3
     * pending), the roster is derived from the students seen in T03. The roster
     * keeps its own checkpoint, so turning this on later also projects the
     * enrollments ingested while it was off.
     */
    private boolean t02RosterEnabled;
}
