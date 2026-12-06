package ar.edu.utn.frc.tup.p4.services.kafka;

import ar.edu.utn.frc.tup.p4.configs.KafkaIntegrationProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.function.Supplier;

/**
 * Waits for a Kafka send and repeats it when the broker does not accept it,
 * using the retry policy of the platform contract. Meant to run off the request
 * thread, because it blocks while waiting for the broker.
 */
@Component
public class RetryingEventSender {

    /** Records every attempt the broker did not accept. */
    private static final Logger LOG = LoggerFactory.getLogger(RetryingEventSender.class);

    /** Supplies how many times and how far apart a failed send is retried. */
    private final KafkaIntegrationProperties properties;

    /**
     * Creates the sender.
     * @param integrationProperties Kafka settings holding the retry policy
     */
    public RetryingEventSender(KafkaIntegrationProperties integrationProperties) {
        this.properties = integrationProperties;
    }

    /**
     * Sends until the broker accepts the event or the attempts run out. Each
     * attempt must reuse the same envelope, so a consumer that received one
     * attempt it never acknowledged can drop the duplicate by eventId.
     * @param attempt starts one send and returns its pending result
     * @param description what is being sent, for the log
     * @return true when the broker accepted the event, false when it gave up
     */
    public boolean send(Supplier<CompletableFuture<?>> attempt, String description) {
        int attempts = Math.max(1, properties.getRetryAttempts());
        for (int number = 1; number <= attempts; number++) {
            try {
                attempt.get().get();
                return true;
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return false;
            } catch (ExecutionException | RuntimeException exception) {
                LOG.warn("{} failed on attempt {} of {}", description, number, attempts, exception);
                if (number < attempts && !pauseBeforeRetry()) {
                    return false;
                }
            }
        }
        return false;
    }

    /**
     * Waits the configured backoff between two attempts.
     * @return false when the thread was interrupted and the retries must stop
     */
    private boolean pauseBeforeRetry() {
        try {
            Thread.sleep(properties.getRetryBackoffMs());
            return true;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
