package ar.edu.utn.frc.tup.p4.configs;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Settings of the Outbox publisher (outbox.publisher prefix).
 */
@Getter
@Setter
@NoArgsConstructor
@Component
@ConfigurationProperties(prefix = "outbox.publisher")
public class OutboxPublisherProperties {

    /** Destination topic of the administration domain events. */
    private String topic;

    /** Maximum number of rows published per cycle. */
    private int batchSize;

    /** Maximum wait for the broker acknowledgement, in ms. */
    private long sendTimeoutMs;

    /** Longest wait of send() for metadata, in ms (max.block.ms). */
    private long sendBlockMs;

    /** Maximum number of attempts (including the first one) before the DLT. */
    private int maxRetries;

    /** Base delay of the exponential backoff, in ms. */
    private long backoffBaseMs;

    /** Maximum delay of the exponential backoff, in ms. */
    private long backoffMaxMs;

    /** Dead Letter Topic for rows that exhausted the retry budget. */
    private String dltTopic;
}
