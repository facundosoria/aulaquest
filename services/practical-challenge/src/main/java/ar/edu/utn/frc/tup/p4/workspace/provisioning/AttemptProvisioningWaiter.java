package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.AttemptProvisioningState;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Waits for the background provisioning of an attempt to finish, for the
 * callers that did not ask to be answered asynchronously. It polls the row with
 * a cheap read of two columns, each read in its own short transaction, so it
 * never holds a database transaction or connection while it sleeps. The wait is
 * bounded by {@code app.attempts.provisioning.sync-wait}.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class AttemptProvisioningWaiter {

    /** Attempt repository, source of the provisioning state. */
    private final AttemptJpaRepository repository;

    /** Provisioning configuration: the wait and the poll interval. */
    private final AttemptProvisioningProperties properties;

    /** Time source of the deadline. */
    private final Clock clock;

    /** Pause between two reads. */
    private final Sleeper sleeper;

    /**
     * Creates the waiter that really sleeps.
     * @param attemptRepository the attempt repository
     * @param provisioningProperties the provisioning configuration
     * @param timeSource the time source
     */
    @Autowired
    public AttemptProvisioningWaiter(AttemptJpaRepository attemptRepository,
            AttemptProvisioningProperties provisioningProperties, Clock timeSource) {
        this(attemptRepository, provisioningProperties, timeSource, pause -> Thread.sleep(pause.toMillis()));
    }

    /**
     * Creates the waiter with an explicit pause, so a test never sleeps for real.
     * @param attemptRepository the attempt repository
     * @param provisioningProperties the provisioning configuration
     * @param timeSource the time source
     * @param pauseBetweenReads how a pause is taken
     */
    AttemptProvisioningWaiter(AttemptJpaRepository attemptRepository,
            AttemptProvisioningProperties provisioningProperties, Clock timeSource, Sleeper pauseBetweenReads) {
        this.repository = attemptRepository;
        this.properties = provisioningProperties;
        this.clock = timeSource;
        this.sleeper = pauseBetweenReads;
    }

    /**
     * Waits until the attempt is no longer PROVISIONING or the wait runs out.
     * @param attemptId the attempt to wait for
     * @return the outcome: READY or FAILED when the job finished, PROVISIONING when the wait ran out
     * @throws AttemptNotFoundException when the row does not exist
     */
    @SuppressWarnings("PMD.AvoidInstantiatingObjectsInLoops")
    public Outcome await(String attemptId) {
        Instant deadline = clock.instant().plus(properties.getSyncWait());
        while (true) {
            AttemptProvisioningState state = repository.findProvisioningState(attemptId)
                    .orElseThrow(() -> new AttemptNotFoundException(attemptId));
            ProvisioningStatus status = state.getProvisioningStatus() == null
                    ? ProvisioningStatus.READY : state.getProvisioningStatus();
            if (status != ProvisioningStatus.PROVISIONING) {
                return new Outcome(status, state.getProvisioningErrorCode(),
                        fields(state.getProvisioningErrorFields()));
            }
            Duration left = Duration.between(clock.instant(), deadline);
            if (left.isZero() || left.isNegative()) {
                return new Outcome(ProvisioningStatus.PROVISIONING, null);
            }
            Duration pause = left.compareTo(properties.getSyncPollInterval()) < 0
                    ? left : properties.getSyncPollInterval();
            try {
                sleeper.sleep(pause);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return new Outcome(ProvisioningStatus.PROVISIONING, null);
            }
        }
    }

    /**
     * Result of a wait.
     * @param status READY, FAILED, or PROVISIONING when the wait ran out
     * @param errorCode the stable failure code when FAILED, otherwise the last retried code or null
     * @param fields bounded names of the facts that changed, when the failure is a context conflict
     */
    public record Outcome(ProvisioningStatus status, String errorCode, List<String> fields) {

        /**
         * Creates an outcome without field detail.
         * @param nextStatus READY, FAILED or PROVISIONING
         * @param failureCode stable failure code, or null
         */
        public Outcome(ProvisioningStatus nextStatus, String failureCode) {
            this(nextStatus, failureCode, List.of());
        }
    }

    private static List<String> fields(String stored) {
        return stored == null || stored.isBlank() ? List.of() : List.of(stored.split(","));
    }

    /** Takes a pause between two reads. */
    @FunctionalInterface
    interface Sleeper {
        /**
         * Pauses the calling thread.
         * @param duration how long to pause
         * @throws InterruptedException when the thread is interrupted
         */
        void sleep(Duration duration) throws InterruptedException;
    }
}
