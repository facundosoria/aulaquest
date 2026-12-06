package ar.edu.utn.frc.tup.p4.events.kafka;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Configuration of how this service publishes to the platform event bus,
 * under {@code app.events.kafka}. Every name is configurable. Registered
 * unconditionally (unlike the producer bean in
 * {@link PlatformEventBusKafkaConfiguration}, gated by {@link #enabled}) so
 * {@link EventPublisher} can always be wired.
 */
@Getter
@Setter
@NoArgsConstructor
@Component
@ConfigurationProperties(prefix = "app.events.kafka")
@SuppressWarnings("PMD.CommentSize")
public class PlatformEventBusProperties {

    /**
     * Default of {@link #sendTimeoutMs}, in milliseconds. Deliberately short:
     * a dispatcher cycle must never wait on the Kafka producer's own {@code
     * delivery.timeout.ms} (120 s by default) while the broker is down; a
     * timed-out attempt leaves the row pending for the next cycle.
     */
    private static final long DEFAULT_SEND_TIMEOUT_MS = 1_500;

    /** Default of {@link #outboxInitialBackoff}, the wait after the first failed delivery. */
    private static final Duration DEFAULT_OUTBOX_INITIAL_BACKOFF = Duration.ofSeconds(5);

    /** Default of {@link #outboxMaxBackoff}, the longest wait between two attempts. */
    private static final Duration DEFAULT_OUTBOX_MAX_BACKOFF = Duration.ofMinutes(5);

    /** Default of {@link #outboxAlertAttempts}. */
    private static final int DEFAULT_OUTBOX_ALERT_ATTEMPTS = 10;

    /**
     * Whether the platform event bus producer bean is registered at all.
     * Independent from {@code app.engine.sandbox.mode}: that property only
     * picks how a submission is evaluated (in-process vs. a real Sandbox
     * dispatch), and coupling it to this producer meant the two things this
     * service needs to run at once for a real cross-service demo — local
     * evaluation (the only mode that works end-to-end today) and real events
     * reaching Motor — were mutually exclusive. Confirmed with Motor
     * (G09, registro-2-tema05-practical.md): they need
     * {@code PRACTICAL_CONTENT_PERSISTED}/{@code ATTEMPT_FINALIZED}/
     * {@code CHALLENGE_CORRECTED} regardless of how we evaluate.
     */
    private boolean enabled;

    /**
     * Topic the events of this service are published to. The bus exposes fixed
     * topics that teams cannot create their own of; the default is the real
     * name and matches {@code application.yml}.
     */
    private String topic = "challenges.events";

    /**
     * Event type of the fact fired once, the first time a professor's
     * practical challenge content (profile, base scenario and test cases)
     * becomes complete. Confirmed with the Engine (Tema 03): the payload
     * carries only {@code challengeId} and {@code contentId}, nothing else.
     */
    private String practicalContentPersistedEventType = "PRACTICAL_CONTENT_PERSISTED";

    /**
     * Event type of the fact fired the moment a student's attempt is locked
     * as submitted, distinct from and earlier than the (not yet built)
     * grade-ready event. Proposed, building on the confirmed attempt split
     * of {@code contrato-con-tema-03.md} §6; not yet formally confirmed with
     * the Engine (Tema 03).
     */
    private String attemptFinalizedEventType = "ATTEMPT_FINALIZED";

    /**
     * Event type of the fact fired when an attempt reaches its final correction
     * (the grade-ready event Motor consumes). Its payload is lean: the attempt,
     * the quality and the status.
     */
    private String challengeCorrectedEventType = "CHALLENGE_CORRECTED";

    /**
     * Event type of the fact fired when a professor confirms a new final grade for an attempt
     * Motor already closed. Motor recalculates the result on the same attempt.
     */
    private String gradeRectifiedEventType = "CHALLENGE_GRADE_RECTIFIED";

    /**
     * Event type of the fact fired when a retest batch finished running, so the professor who asked for it is told
     * that the grades are ready to review.
     */
    private String retestFinishedEventType = "PRACTICAL_RETEST_FINISHED";

    /**
     * Event type of the snapshot of dynamic parameters this service declares to the Backoffice, published on
     * every startup with the explicit Kafka key {@code T05_PRACTICES}.
     */
    private String parameterCatalogDeclaredEventType = "PARAMETER_CATALOG_DECLARED";

    /**
     * Name this service reports as the producer of every event it publishes.
     */
    private String producer = "tema-05-practical-challenge-service";

    /**
     * Bound put on each individual {@code kafkaTemplate.send(...).get(...)}
     * call of the outbox dispatcher, in milliseconds: a broker that accepts
     * the connection but never acknowledges degrades in seconds, leaving the
     * row pending for the next cycle, instead of blocking a cycle for
     * minutes.
     */
    private long sendTimeoutMs = DEFAULT_SEND_TIMEOUT_MS;

    /**
     * Wait after the first failed delivery of an outbox event. Each further failure doubles it up to
     * {@link #outboxMaxBackoff}; the event is never given up. Same policy as Motor and G04.
     */
    private Duration outboxInitialBackoff = DEFAULT_OUTBOX_INITIAL_BACKOFF;

    /** Longest wait between two delivery attempts of the same outbox event. */
    private Duration outboxMaxBackoff = DEFAULT_OUTBOX_MAX_BACKOFF;

    /**
     * Failed attempts from which each further failure is logged as an error and counted, as the
     * alert that an event is stuck. The event stays pending.
     */
    private int outboxAlertAttempts = DEFAULT_OUTBOX_ALERT_ATTEMPTS;
}
