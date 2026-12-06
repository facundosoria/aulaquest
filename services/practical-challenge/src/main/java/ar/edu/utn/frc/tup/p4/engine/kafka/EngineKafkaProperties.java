package ar.edu.utn.frc.tup.p4.engine.kafka;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration of how the engine talks to the bus, under
 * {@code app.engine.kafka}: how the sandbox's completion notice is consumed
 * (the event to Motor goes out through the shared platform publisher, configured
 * under {@code app.events.kafka}). Every name is configurable
 * because the topics are fixed and owned by the team that runs the bus.
 */
@Getter
@Setter
@NoArgsConstructor
@ConfigurationProperties(prefix = "app.engine.kafka")
@SuppressWarnings("PMD.CommentSize")
public class EngineKafkaProperties {

    /**
     * Default pause between two retries, in milliseconds.
     */
    private static final long DEFAULT_RETRY_INTERVAL_MS = 1000;

    /**
     * Topic the completion notice of the sandbox arrives in. It is fixed by the
     * team that owns the bus, so it stays configurable; the default is the real
     * name and matches {@code application.yml}.
     */
    private String resultTopic = "sandbox.events";

    /**
     * Event type of the completion notice. The topic carries other events too,
     * so a consumer keeps only the ones of this type.
     */
    private String resultEventType = "EXECUTION_COMPLETED";

    /**
     * Consumer group of this service.
     */
    private String groupId = "practical-challenge-service";

    /**
     * Topic where a record that could not be processed is parked, so it does
     * not block the partition.
     */
    private String deadLetterTopic = "sandbox.events.DLT";

    /**
     * How many times a failed record is retried before it is parked.
     */
    private long retries = 2;

    /**
     * Pause between two retries, in milliseconds.
     */
    private long retryIntervalMs = DEFAULT_RETRY_INTERVAL_MS;
}
