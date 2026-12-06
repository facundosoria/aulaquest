package ar.edu.utn.frc.tup.p4.reporting.consumers;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

// Practical challenges (T05) have no domain topic of their own: practice-service
// publishes on challenges.events next to the challenge engine (Skill Hub
// challenge-engine-kafka-events v1 asks consumers to filter by producer). A
// second listener on that topic in the same group would split its partitions
// with ChallengeEventConsumer, so that consumer hands T05 records over here.
/**
 * Ingestion of the practical challenge events (T05) found on
 * {@code challenges.events}, 08-T1. Off unless
 * {@code ingestion.sources.t05.enabled=true}, which the prod profile sets.
 * While off, the T05 records are dropped instead of being counted as
 * challenge engine (T03) events, and each drop is counted in
 * {@value #DROPPED_METRIC}.
 */
@Slf4j
@Component
public class PracticeChallengeIngestor {

    /** Source team code recorded in the ingestion counters (practical challenges). */
    static final String SOURCE_TEAM = "T05";

    /** Logical consumer name recorded in the idempotency registry. */
    static final String CONSUMER_NAME = "practice-challenges-consumer";

    /** Counter of the T05 records dropped without being stored, tagged by reason. */
    static final String DROPPED_METRIC = RawEnvelopeIngestor.DROPPED_METRIC;

    /** Reason tag of a record dropped while the T05 flag is off. */
    static final String REASON_SOURCE_OFF = "source_off";

    /** Reason tag of a record dropped because no T05 event type is agreed yet. */
    static final String REASON_NO_AGREED_TYPES = "no_agreed_types";

    /** A drop is logged at INFO on the first one and then once every this many. */
    static final long LOG_EVERY = 100;

    /** Producer of T05: tema-05-... or, as the engine spells it, THEME-05-... */
    private static final Pattern PRACTICE_PRODUCER = Pattern.compile("^(tema|theme)-05-.+");

    /** Shared envelope-only ingestion. */
    private final RawEnvelopeIngestor rawEnvelopeIngestor;

    /** Whether the T05 records are stored. */
    private final boolean enabled;

    /** T05 event types that are stored; empty stores nothing. */
    private final Set<String> acceptedEventTypes;

    /** Records dropped while the flag is off. */
    private final Counter droppedSourceOff;

    /** Records dropped with the flag on but no agreed event type. */
    private final Counter droppedNoAgreedTypes;

    /** Drops while the flag is off, for the log sampling (not the metric). */
    private final AtomicLong sourceOffTally = new AtomicLong();

    /** Drops without agreed types, for the log sampling (not the metric). */
    private final AtomicLong noAgreedTypesTally = new AtomicLong();

    // practice-service publishes the students' submissions, so a T05 payload
    // may carry their code. Like llm.events, only the agreed event types are
    // ever stored: with the list empty, turning the flag on stores nothing.
    // The prod profile lists the types agreed in tpi-practical-challenge#337.
    /**
     * Creates the T05 ingestion.
     *
     * @param ingestor shared envelope-only ingestion
     * @param sourceEnabled value of {@code ingestion.sources.t05.enabled}
     * @param eventTypes value of {@code ingestion.sources.t05.event-types}
     * @param meterRegistry registry of the dropped-records counter
     */
    public PracticeChallengeIngestor(RawEnvelopeIngestor ingestor,
            @Value("${ingestion.sources.t05.enabled:false}") boolean sourceEnabled,
            @Value("${ingestion.sources.t05.event-types:}") Set<String> eventTypes,
            MeterRegistry meterRegistry) {
        this.rawEnvelopeIngestor = ingestor;
        this.enabled = sourceEnabled;
        this.acceptedEventTypes = eventTypes.stream()
                .map(String::strip)
                .filter(type -> !type.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
        this.droppedSourceOff = RawEnvelopeIngestor.droppedCounter(meterRegistry, SOURCE_TEAM, REASON_SOURCE_OFF);
        this.droppedNoAgreedTypes =
                RawEnvelopeIngestor.droppedCounter(meterRegistry, SOURCE_TEAM, REASON_NO_AGREED_TYPES);
    }

    /**
     * Tells whether an envelope was published by practice-service.
     *
     * @param producer producer of the envelope, may be null
     * @return true for a T05 producer
     */
    public boolean isPracticeProducer(String producer) {
        return producer != null && PRACTICE_PRODUCER.matcher(producer.strip().toLowerCase(Locale.ROOT)).matches();
    }

    /**
     * Stores a T05 record of an agreed type, or drops and counts it while the
     * source is off or no type is agreed.
     *
     * @param record the Kafka record (value = envelope)
     */
    public void ingest(ConsumerRecord<String, String> record) {
        if (!enabled) {
            drop(record, droppedSourceOff, sourceOffTally, REASON_SOURCE_OFF);
            return;
        }
        if (acceptedEventTypes.isEmpty()) {
            drop(record, droppedNoAgreedTypes, noAgreedTypesTally, REASON_NO_AGREED_TYPES);
            return;
        }
        rawEnvelopeIngestor.ingest(record, SOURCE_TEAM, CONSUMER_NAME, acceptedEventTypes);
    }

    // The counter tells how many records were lost if the flag is turned on
    // late; the log keeps one line per hundred instead of one per record.
    // Counting the drops before this one logs the 1st, the 101st, the 201st...
    // The sampling keeps its own atomic tally: the metric may be disabled (a
    // no-op counter always reads 0) and its read and increment are not atomic.
    private void drop(ConsumerRecord<String, String> record, Counter counter, AtomicLong tally, String reason) {
        long droppedBefore = tally.getAndIncrement();
        counter.increment();
        if (droppedBefore % LOG_EVERY == 0) {
            log.info("Dropped T05 records on {}: {} so far ({}), last partition={} offset={}",
                    record.topic(), droppedBefore + 1, reason, record.partition(), record.offset());
        } else {
            log.debug("Dropped T05 record on {} partition={} offset={}: {}",
                    record.topic(), record.partition(), record.offset(), reason);
        }
    }

}
