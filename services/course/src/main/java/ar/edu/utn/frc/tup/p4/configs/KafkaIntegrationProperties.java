package ar.edu.utn.frc.tup.p4.configs;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Configuration owned by the Courses and Enrollments Kafka integration. */
@Getter
@Setter
@NoArgsConstructor
@ConfigurationProperties(prefix = "app.kafka")
public final class KafkaIntegrationProperties {

    /**
     * Default ceiling for how long send() may block. Well under the gateway's
     * patience, so a dead broker never turns a saved write into a 503.
     */
    private static final int DEFAULT_MAX_BLOCK_MS = 2000;

    /** Retries the platform contract asks for before the dead letter topic. */
    private static final int DEFAULT_RETRY_ATTEMPTS = 3;

    /** Milliseconds between retries, as the platform contract defines them. */
    private static final long DEFAULT_RETRY_BACKOFF_MS = 2000L;

    /** Kafka broker addresses used to establish the initial connection. */
    private String bootstrapServers = "localhost:9092";

    /** Topic where events owned by the Courses domain are published. */
    private String courseEventsTopic = "courses.events";

    /** Topic where LLM calibration results are consumed. */
    private String calibrationEventsTopic = "llm.events";

    /** Topic owned by the users service where registrations are announced. */
    private String userEventsTopic = "users.events";

    /** Topic owned by the Notifications service where alerts are requested. */
    private String notificationEventsTopic = "notifications.events";

    /** Topic owned by Backoffice where global parameter changes are announced. */
    private String administrationEventsTopic = "administration.events";

    /** Consumer group for course parameter events from administration.events. */
    private String courseParametersGroup = "tema-02-course-parameters-group";

    /** Topic where each service declares the parameters it can read. */
    private String parametersCatalogTopic = "courses.events";

    /** Producer identifier agreed for the Courses parameter catalog. */
    private String parametersCatalogProducer = "tema-02-cursos";

    /** Whether this instance publishes its parameter catalog after startup. */
    private boolean parametersCatalogEnabled = true;

    /**
     * Whether a pending enrollment notifies the cohort professors. Off until
     * Notifications agrees the event shape: publishing an event nobody accepts
     * would only fill their dead letter topic.
     */
    private boolean notifyPendingEnrollments;

    /** Consumer-group identifier used by this microservice. */
    private String consumerGroup = "tema-02-course-group";

    /** Milliseconds send() may block waiting for broker metadata. */
    private int maxBlockMs = DEFAULT_MAX_BLOCK_MS;

    /** Indicates whether Kafka listeners start with the application context. */
    private boolean listenerAutoStartup = true;

    /**
     * Where a new consumer group starts reading. "earliest" so a brand new
     * group picks up the registrations already waiting in the topic and the
     * ones published while this service was down. Reprocessing is safe: an
     * enrollment that already exists is a no-op.
     */
    private String autoOffsetReset = "earliest";

    /** Times a failed record is retried before going to the dead letter topic. */
    private int retryAttempts = DEFAULT_RETRY_ATTEMPTS;

    /** Milliseconds between retries of a failed record. */
    private long retryBackoffMs = DEFAULT_RETRY_BACKOFF_MS;

    /** Suffix appended to the source topic to name its dead letter topic. */
    private String deadLetterSuffix = ".DLT";

    /** Enables the background relay of records committed into the transactional outbox. */
    private boolean outboxEnabled = true;

    /** Default number of due outbox records leased by one relay poll. */
    private static final int DEFAULT_OUTBOX_BATCH_SIZE = 50;

    /** Default duration, in milliseconds, of a relay lease. */
    private static final long DEFAULT_OUTBOX_LOCK_TIMEOUT_MS = 30_000L;

    /** Default delay, in milliseconds, before the first outbox relay retry. */
    private static final long DEFAULT_OUTBOX_RETRY_BACKOFF_MS = 1_000L;

    /** Default upper bound, in milliseconds, of outbox relay retry delays. */
    private static final long DEFAULT_OUTBOX_RETRY_MAX_MS = 300_000L;

    /** Number of due outbox records leased by one relay poll. */
    private int outboxBatchSize = DEFAULT_OUTBOX_BATCH_SIZE;

    /** How long a relay node owns a record before another node may recover it. */
    private long outboxLockTimeoutMs = DEFAULT_OUTBOX_LOCK_TIMEOUT_MS;

    /** Delay before the first retry of a failed relay attempt. */
    private long outboxRetryBackoffMs = DEFAULT_OUTBOX_RETRY_BACKOFF_MS;

    /** Ceiling for exponential relay retry delays. */
    private long outboxRetryMaxMs = DEFAULT_OUTBOX_RETRY_MAX_MS;
}
