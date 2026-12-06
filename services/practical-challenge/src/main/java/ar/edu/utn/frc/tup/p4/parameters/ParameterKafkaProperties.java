package ar.edu.utn.frc.tup.p4.parameters;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * How this service consumes the dynamic parameters of the Backoffice, under {@code app.parameters.kafka}.
 */
@Getter
@Setter
@NoArgsConstructor
@Component
@ConfigurationProperties(prefix = "app.parameters.kafka")
@SuppressWarnings("PMD.CommentSize")
public class ParameterKafkaProperties {

    /** Default of {@link #retryIntervalMs}. */
    private static final long DEFAULT_RETRY_INTERVAL_MS = 1_000;

    /** Default of {@link #retries}. */
    private static final long DEFAULT_RETRIES = 2;

    /** Whether the administration topic is consumed at all. Off by default until the topic is provisioned. */
    private boolean enabled;

    /** Topic the Backoffice publishes its parameter events to. */
    private String topic = "administration.events";

    /** Own consumer group, so this service reads the topic independently of the other consumers. */
    private String groupId = "tema-05-practical-challenge-parameter-group";

    /**
     * Topic where a record that cannot be processed is parked: the dead-letter topic of the administration
     * domain, which the event bus owner provisions. The broker does not create topics on its own.
     */
    private String deadLetterTopic = "administration.events.DLT";

    /** Wait between two attempts of a failing record, in milliseconds. */
    private long retryIntervalMs = DEFAULT_RETRY_INTERVAL_MS;

    /** Retries of a failing record before it is parked. */
    private long retries = DEFAULT_RETRIES;
}
